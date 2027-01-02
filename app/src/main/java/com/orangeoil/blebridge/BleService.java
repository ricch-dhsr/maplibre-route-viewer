package com.orangeoil.blebridge;

import android.app.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.*;

@SuppressWarnings("deprecation")
public class BleService extends Service {
    static volatile boolean running;
    static volatile String status="Idle — select a role";
    static volatile String currentMode="";
    static final String QUEUE="com.orangeoil.blebridge.QUEUE", CANCEL="com.orangeoil.blebridge.CANCEL";
    static final String PREF="bridge";
    private byte[] pairingKey;
    private String localToken;
    private Protocol.Request request;
    private boolean commandRegistered, radioMonitorRegistered;
    private boolean receiverStarting, receiverReady, receiverEverReady;
    private long receiverEpoch;
    private AdvertiseCallback legacyCallback;
    private AdvertisingSetCallback extendedCallback;
    private final Set<String> liveClients=new HashSet<>();
    private final ArrayList<EnsureWaiter> ensureWaiters=new ArrayList<>();
    private static class EnsureWaiter {
        final String id,success;
        EnsureWaiter(String i,String s){id=i;success=s;}
    }
    private static final String CHANNEL="ble_bridge", LOG="ble-bridge.log";
    private static final Object LOG_LOCK=new Object();
    private final Handler h=new Handler(Looper.getMainLooper());
    private BluetoothManager manager;
    private BluetoothAdapter adapter;
    private BluetoothLeAdvertiser advertiser;
    private BluetoothLeScanner scanner;
    private BluetoothGattServer server;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic writeChar,ackChar;
    private UUID serviceUuid;
    private boolean active,coded,receiver,scanning,pending;
    private long queuedAt, detectedAt,connectedAt,writeAt,lastAttemptAt,deadline;
    private int messageId,frameIndex,attempts,rssi,successes,failedAttempts,pendingTimeoutMinutes;
    private String linkPhy="unknown";
        private final Map<String,Assembly> assemblies=new HashMap<>();
    
    private static class Assembly {
        final int id,total;
        int next;
        final ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        byte[] ack;
        Assembly(int i,int t){id=i;total=t;}
    }
    private static long now(){return SystemClock.elapsedRealtime();}
    private static String seconds(long millis){return String.format(Locale.US,"%.2f s",millis/1000.0);}
    private static String phy(int p){return p==BluetoothDevice.PHY_LE_CODED?"Coded":p==BluetoothDevice.PHY_LE_2M?"2M":p==BluetoothDevice.PHY_LE_1M?"1M":"unknown";}
    private void record(String line){
        String stamp=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",Locale.US).format(new Date());
        synchronized(LOG_LOCK){
            try{
                File f=new File(getFilesDir(),LOG);
                if(f.length()>256*1024){
                    byte[] old=Files.readAllBytes(f.toPath());int from=Math.max(0,old.length-128*1024);
                    while(from<old.length&&old[from]!='\n')from++;
                    try(FileOutputStream out=new FileOutputStream(f,false)){out.write(old,Math.min(from+1,old.length),Math.max(0,old.length-from-1));}
                }
                try(FileOutputStream out=openFileOutput(LOG,MODE_APPEND)){out.write((stamp+" | "+line+"\n").getBytes(StandardCharsets.UTF_8));}
            }catch(IOException ignored){}
        }
    }
    static String readLog(Context c){
        synchronized(LOG_LOCK){
            try{return new String(Files.readAllBytes(new File(c.getFilesDir(),LOG).toPath()),StandardCharsets.UTF_8);}
            catch(IOException e){return "No diagnostic entries yet.";}
        }
    }
    static String latestLog(Context c){
        String[] rows=readLog(c).split("\n");StringBuilder out=new StringBuilder();
        for(int i=rows.length-1;i>=Math.max(0,rows.length-28);i--)out.append(rows[i]).append('\n');return out.toString();
    }
    static void clearLog(Context c){synchronized(LOG_LOCK){c.deleteFile(LOG);}}
    private void say(String text){status=text;record(text);if(active)notifyStatus();}
    private Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,1,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,2,new Intent(this,BleService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_notify_sync)
                .setContentTitle("BLE Route Bridge — "+(receiver?"receiver":"sender")).setContentText(status)
                .setStyle(new Notification.BigTextStyle().bigText(status)).setOngoing(true).setOnlyAlertOnce(true)
                .setContentIntent(open).addAction(new Notification.Action.Builder(null,"Stop",stop).build()).build();
    }
    private void notifyStatus(){try{getSystemService(NotificationManager.class).notify(101,notification());}catch(Exception ignored){}}
    private android.content.SharedPreferences prefs(){return getSharedPreferences(PREF,MODE_PRIVATE);}
    private void addEnsure(String id,String success){
        if(ensureWaiters.size()>=16){
            EnsureWaiter old=ensureWaiters.remove(0);
            EnsureReceiverActivity.reply(this,old.id,"ERROR","Too many pending receiver checks");
        }
        EnsureWaiter waiter=new EnsureWaiter(id,success);
        ensureWaiters.add(waiter);
        h.postDelayed(()->{
            if(ensureWaiters.remove(waiter)){
                record("Receiver check: ERROR — health check timed out");
                EnsureReceiverActivity.reply(this,waiter.id,"ERROR","Receiver health check timed out; see Bridge log");
            }
        },15000L);
    }
    private void answerEnsures(String error,String detail){
        for(EnsureWaiter w:ensureWaiters){
            String code=error==null?w.success:error;
            record("Receiver check: "+code+" — "+detail);
            EnsureReceiverActivity.reply(this,w.id,code,detail);
        }
        ensureWaiters.clear();
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent!=null&&"STOP".equals(intent.getAction())){
            prefs().edit().putBoolean("receiver_wanted",false).commit();
            answerEnsures("ERROR","Receiver stopped by user");
            say("Stopped by user");stopSelf();return START_NOT_STICKY;
        }
        boolean restored=intent==null;
        boolean ensure=!restored&&intent.getBooleanExtra("ensure",false);
        String id=ensure?intent.getStringExtra("request_id"):"";
        String mode=restored?(prefs().getBoolean("receiver_wanted",false)?"receive":""):intent.getStringExtra("mode");
        if(active){
            if(ensure){
                if(!receiver)EnsureReceiverActivity.reply(this,id,"ERROR","Bridge is armed as sender, not tablet receiver");
                else{
                    ReceiverPolicy.Decision decision=receiverDecision();
                    if(decision==ReceiverPolicy.Decision.HEALTHY){
                        record("Receiver check: ALREADY_RUNNING — advertising confirmed, no restart");
                        EnsureReceiverActivity.reply(this,id,"ALREADY_RUNNING","Receiver advertising confirmed; unchanged");
                    }else{
                        addEnsure(id,receiverStarting&&!receiverEverReady?"STARTED":"RECOVERED");
                        reconcileReceiver("Tasker health check");
                    }
                }
            }
            return receiver?START_STICKY:START_NOT_STICKY;
        }
        if(!"receive".equals(mode)&&!"send".equals(mode)){stopSelf();return START_NOT_STICKY;}
        receiver="receive".equals(mode);coded=restored?prefs().getBoolean("coded",true):intent.getBooleanExtra("coded",false);
        currentMode=mode;
        active=true;running=true;status="Starting "+(receiver?"receiver":"sender")+"…";
        if(ensure)addEnsure(id,"STARTED");
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Bluetooth route bridge",NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        try{
            startForeground(101,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            pairingKey=Protocol.decodeKey(prefs().getString("pair",""));
            localToken=prefs().getString("local","");
            serviceUuid=Protocol.service(pairingKey);
            manager=getSystemService(BluetoothManager.class);adapter=manager==null?null:manager.getAdapter();
            if(adapter==null)throw new IllegalStateException("Bluetooth adapter unavailable");
            prefs().edit().putString("role",mode).putBoolean("receiver_wanted",receiver).commit();
            record("SESSION "+mode+" | "+Build.MANUFACTURER+" "+Build.MODEL+" | Android "+Build.VERSION.RELEASE+" | "+(coded?"Coded PHY":"standard 1M")+(restored?" | restored by Android":""));
            if(receiver){
                IntentFilter filter=new IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
                if(Build.VERSION.SDK_INT>=33)registerReceiver(radioMonitor,filter,Context.RECEIVER_EXPORTED);
                else registerReceiver(radioMonitor,filter);
                radioMonitorRegistered=true;
                reconcileReceiver(restored?"Android service recovery":"startup");
                h.removeCallbacks(receiverHealthTick);h.postDelayed(receiverHealthTick,15000L);
                return START_STICKY;
            }
            if(!adapter.isEnabled())throw new IllegalStateException("Bluetooth is not enabled");
            if(coded&&(!adapter.isLeCodedPhySupported()||!adapter.isLeExtendedAdvertisingSupported()))throw new IllegalStateException("Coded PHY / extended advertising unavailable");
            armSender();
        }catch(Exception e){
            answerEnsures("ERROR","Startup failed: "+e.getClass().getSimpleName());
            prefs().edit().putBoolean("receiver_wanted",false).commit();
            fatal("Start failed: "+e.getMessage());
        }
        return START_NOT_STICKY;
    }
    private void fatal(String message){say(message);stopSelf();}
    private boolean radioOn(){
        try{return adapter!=null&&adapter.isEnabled();}catch(Exception e){return false;}
    }
    private ReceiverPolicy.Decision receiverDecision(){
        return ReceiverPolicy.decide(radioOn(),receiverStarting,receiverReady,server!=null&&advertiser!=null,!liveClients.isEmpty());
    }
    private final BroadcastReceiver radioMonitor=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(active&&receiver&&BluetoothAdapter.ACTION_STATE_CHANGED.equals(intent.getAction())){
                // Re-read adapter state rather than trusting external broadcast extras.
                reconcileReceiver("Bluetooth state changed");
            }
        }
    };
    private final Runnable receiverHealthTick=new Runnable(){
        @Override public void run(){
            if(active&&receiver){
                reconcileReceiver("periodic receiver check");
                h.postDelayed(this,15000L);
            }
        }
    };
    private boolean receiverCurrent(long epoch){return active&&receiver&&epoch==receiverEpoch;}
    private void reconcileReceiver(String reason){
        if(!active||!receiver)return;
        switch(receiverDecision()){
            case WAIT_BLUETOOTH:
                if(receiverStarting||receiverReady||server!=null||advertiser!=null)releaseReceiver();
                if(!status.startsWith("Bluetooth off"))say("Bluetooth off — receiver waiting for Bluetooth to return");
                answerEnsures("ERROR","Bluetooth disabled or permission unavailable; waiting for radio");
                break;
            case HEALTHY: answerEnsures(null,"Receiver advertising confirmed");break;
            case WAIT_START: case WAIT_CONNECTED: break;
            case START: startReceiver(reason);break;
        }
    }
    private void releaseReceiver(){
        receiverEpoch++; receiverStarting=false;receiverReady=false;
        BluetoothLeAdvertiser oldAdvertiser=advertiser;advertiser=null;
        AdvertiseCallback oldLegacy=legacyCallback;legacyCallback=null;
        AdvertisingSetCallback oldExtended=extendedCallback;extendedCallback=null;
        BluetoothGattServer oldServer=server;server=null;
        if(oldAdvertiser!=null){
            try{if(oldExtended!=null)oldAdvertiser.stopAdvertisingSet(oldExtended);else if(oldLegacy!=null)oldAdvertiser.stopAdvertising(oldLegacy);}catch(Exception ignored){}
        }
        if(oldServer!=null)try{oldServer.close();}catch(Exception ignored){}
        liveClients.clear();assemblies.clear();
    }
    private void receiverFailure(long epoch,String reason){
        if(!receiverCurrent(epoch))return;
        releaseReceiver();say("Receiver unavailable — "+reason+"; will retry");
        answerEnsures("ERROR",reason+"; recovery will retry");
    }
    private void receiverReady(long epoch,String message){
        if(!receiverCurrent(epoch)||receiverReady&&!receiverStarting)return;
        receiverStarting=false;receiverReady=true;
        boolean recovered=receiverEverReady;receiverEverReady=true;
        say(message+(recovered?" (recovered)":""));
        answerEnsures(null,"Receiver advertising confirmed");
    }
    private void startReceiver(String reason){
        releaseReceiver();
        long epoch=receiverEpoch;
        receiverStarting=true;receiverReady=false;
        say("Starting receiver — "+reason);
        try{
            if(coded&&(!adapter.isLeCodedPhySupported()||!adapter.isLeExtendedAdvertisingSupported()))throw new IllegalStateException("Coded PHY / extended advertising unavailable");
            advertiser=adapter.getBluetoothLeAdvertiser();
            if(advertiser==null)throw new IllegalStateException("BLE advertiser unavailable");
            legacyCallback=new AdvertiseCallback(){
                @Override public void onStartSuccess(AdvertiseSettings s){h.post(()->receiverReady(epoch,"Receiver ready — standard BLE, advertising"));}
                @Override public void onStartFailure(int e){h.post(()->receiverFailure(epoch,"Advertising failed: "+e));}
            };
            extendedCallback=new AdvertisingSetCallback(){
                @Override public void onAdvertisingSetStarted(AdvertisingSet set,int power,int result){h.post(()->{
                    if(result==ADVERTISE_SUCCESS)receiverReady(epoch,"Receiver ready — Coded PHY advertising, tx "+power+" dBm");
                    else receiverFailure(epoch,"Coded advertising failed: "+result);
                });}
                @Override public void onAdvertisingEnabled(AdvertisingSet set,boolean enabled,int result){h.post(()->{
                    if(!receiverCurrent(epoch))return;
                    if(enabled&&result==ADVERTISE_SUCCESS)receiverReady(epoch,"Receiver ready — Coded PHY advertising");
                    else if(!enabled||result!=ADVERTISE_SUCCESS)advertisingLost(epoch,"Advertising disabled or failed");
                });}
                @Override public void onAdvertisingSetStopped(AdvertisingSet set){h.post(()->advertisingLost(epoch,"Advertising set stopped"));}
            };
            server=manager.openGattServer(this,serverCallback(epoch));
            if(server==null)throw new IllegalStateException("Unable to open GATT server");
            BluetoothGattService s=new BluetoothGattService(serviceUuid,BluetoothGattService.SERVICE_TYPE_PRIMARY);
            s.addCharacteristic(new BluetoothGattCharacteristic(Protocol.WRITE,BluetoothGattCharacteristic.PROPERTY_WRITE,BluetoothGattCharacteristic.PERMISSION_WRITE));
            s.addCharacteristic(new BluetoothGattCharacteristic(Protocol.ACK,BluetoothGattCharacteristic.PROPERTY_READ,BluetoothGattCharacteristic.PERMISSION_READ));
            if(!server.addService(s))throw new IllegalStateException("GATT service registration rejected");
            h.postDelayed(()->{if(receiverCurrent(epoch)&&receiverStarting)receiverFailure(epoch,"Receiver startup timed out");},12000);
        }catch(Exception e){receiverFailure(epoch,e.getClass().getSimpleName()+": "+e.getMessage());}
    }
    private void advertisingLost(long epoch,String reason){
        if(!receiverCurrent(epoch))return;
        receiverReady=false;receiverStarting=false;
        record(reason+" — receiver health lost");
        if(liveClients.isEmpty())receiverFailure(epoch,reason);
        else say("Advertising stopped — waiting for current transfer to disconnect");
    }
    private void advertise(long epoch){
        if(!receiverCurrent(epoch))return;
        AdvertiseData data=new AdvertiseData.Builder().addServiceUuid(new ParcelUuid(serviceUuid)).setIncludeDeviceName(false).build();
        if(coded){
            AdvertisingSetParameters p=new AdvertisingSetParameters.Builder().setLegacyMode(false).setConnectable(true).setScannable(false)
                    .setPrimaryPhy(BluetoothDevice.PHY_LE_CODED).setSecondaryPhy(BluetoothDevice.PHY_LE_CODED)
                    .setInterval(AdvertisingSetParameters.INTERVAL_LOW).setTxPowerLevel(AdvertisingSetParameters.TX_POWER_HIGH).build();
            advertiser.startAdvertisingSet(p,data,null,null,null,extendedCallback);
        }else{
            AdvertiseSettings p=new AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                    .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH).setConnectable(true).setTimeout(0).build();
            advertiser.startAdvertising(p,data,legacyCallback);
        }
    }
    private BluetoothGattServerCallback serverCallback(long epoch){return new BluetoothGattServerCallback(){
        @Override public void onServiceAdded(int result,BluetoothGattService s){h.post(()->{
            if(!receiverCurrent(epoch))return;
            if(result!=BluetoothGatt.GATT_SUCCESS){receiverFailure(epoch,"GATT registration failed: "+result);return;}
            try{advertise(epoch);}catch(Exception e){receiverFailure(epoch,"Advertising failed: "+e.getClass().getSimpleName());}
        });}
        @Override public void onConnectionStateChange(BluetoothDevice device,int result,int state){h.post(()->{
            if(!receiverCurrent(epoch))return;
            if(state==BluetoothProfile.STATE_CONNECTED){
                liveClients.add(device.getAddress());
                record("Receiver: client connected (GATT "+result+")");
                try{server.readPhy(device);}catch(Exception ignored){}
            }else if(state==BluetoothProfile.STATE_DISCONNECTED){
                assemblies.remove(device.getAddress());
                liveClients.remove(device.getAddress());
                record("Receiver: client disconnected (GATT "+result+")");
                if(!receiverReady&&!receiverStarting&&liveClients.isEmpty())reconcileReceiver("client disconnected");
            }
        });}
        @Override public void onPhyRead(BluetoothDevice d,int tx,int rx,int result){h.post(()->{if(receiverCurrent(epoch))record("Receiver PHY read: tx="+phy(tx)+" rx="+phy(rx)+" status="+result);});}
        @Override public void onPhyUpdate(BluetoothDevice d,int tx,int rx,int result){h.post(()->{if(receiverCurrent(epoch))record("Receiver PHY update: tx="+phy(tx)+" rx="+phy(rx)+" status="+result);});}
        @Override public void onCharacteristicWriteRequest(BluetoothDevice d,int request,BluetoothGattCharacteristic c,boolean prepared,boolean response,int offset,byte[] value){
            byte[] copy=value==null?null:value.clone();
            h.post(()->{
                if(!receiverCurrent(epoch)||server==null)return;
                int result=BluetoothGatt.GATT_FAILURE;
                try{
                    if(c.getUuid().equals(Protocol.WRITE)&&!prepared&&offset==0&&Protocol.validFrame(copy)){
                        int id=Protocol.id(copy),index=copy[5]&255;String address=d.getAddress();
                        Assembly a=assemblies.get(address);
                        int total=copy[4]&255;
                        if(index==0){
                            if(assemblies.size()>=16&&!assemblies.containsKey(address))assemblies.clear();
                            a=new Assembly(id,total);assemblies.put(address,a);
                        }
                        if(a!=null&&a.id==id&&a.total==total&&a.next==index){
                            a.buffer.write(copy,6,copy.length-6);a.next++;
                            if(a.next==total){
                                byte[] encrypted=a.buffer.toByteArray();
                                try{
                                    Protocol.Decoded decoded=Protocol.decrypt(pairingKey,id,encrypted,System.currentTimeMillis());
                                    if(handoff(decoded)){
                                        a.ack=Protocol.ack(pairingKey,id,encrypted);
                                        result=BluetoothGatt.GATT_SUCCESS;
                                    }
                                }catch(Exception ex){record("Final frame rejected (invalid key, payload, clock, or handoff): "+ex.getClass().getSimpleName());}
                            }else result=BluetoothGatt.GATT_SUCCESS;
                        }
                    }
                    if(response)server.sendResponse(d,request,result,0,null);
                }catch(Exception e){record("Receiver write error: "+e);}
            });
        }
        @Override public void onCharacteristicReadRequest(BluetoothDevice d,int request,int offset,BluetoothGattCharacteristic c){h.post(()->{
            if(!receiverCurrent(epoch)||server==null)return;
            try{
                Assembly a=assemblies.get(d.getAddress());
                if(c.getUuid().equals(Protocol.ACK)&&offset==0&&a!=null&&a.ack!=null){
                    boolean accepted=server.sendResponse(d,request,BluetoothGatt.GATT_SUCCESS,0,a.ack);
                    record("ACK response "+(accepted?"queued":"rejected")+" for ID "+Integer.toUnsignedString(a.id));
                }else server.sendResponse(d,request,BluetoothGatt.GATT_FAILURE,0,null);
            }catch(Exception e){record("ACK response error: "+e);}
        });}
    };}
    private boolean handoff(Protocol.Decoded decoded){
        android.content.SharedPreferences prefs=getSharedPreferences("handoffs",MODE_PRIVATE);
        String k=decoded.id.toString();String existing=prefs.getString(k,null);
        if(existing!=null){
            if(existing.startsWith("D:")){record("Duplicate authenticated request: ACK only");return true;}
            record("Prior handoff outcome uncertain; refused replay. Check navigation manually.");return false;
        }
        long nowWall=System.currentTimeMillis();
        android.content.SharedPreferences.Editor clean=prefs.edit();
        for(Map.Entry<String,?> e:prefs.getAll().entrySet()){
            String v=String.valueOf(e.getValue());try{if(Protocol.historyExpired(Long.parseLong(v.substring(2)),nowWall))clean.remove(e.getKey());}catch(Exception ignored){}
        }
        if(!clean.commit()){record("Handoff history cleanup failed");return false;}
        ComponentName component=new ComponentName("com.routeviewer.maplibre","com.routeviewer.maplibre.ExternalNavigationReceiver");
        try {
            android.content.pm.ActivityInfo ri=getPackageManager().getReceiverInfo(component,0);
            if(!ri.enabled||!ri.applicationInfo.enabled){record("Oil Route receiver disabled");return false;}
        }catch(Exception e){record("Oil Route receiver unavailable");return false;}
        if(!prefs.edit().putString(k,"P:"+nowWall).commit()){record("Could not reserve request");return false;}
        try{
            Intent nav=new Intent("com.routeviewer.maplibre.NAVIGATE").setComponent(component).putExtra("destination",decoded.destination);
            sendBroadcast(nav);
        }catch(Exception e){prefs.edit().remove(k).commit();record("Oil Route handoff rejected: "+e.getClass().getSimpleName());return false;}
        if(!prefs.edit().putString(k,"D:"+nowWall).commit()){record("Handoff broadcast sent; receipt state uncertain. Verify manually.");return false;}
        successes++;say("Destination #"+successes+" handed off to Oil Route — ACK ready");
        return true;
    }
    private final BroadcastReceiver commands=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(!active||receiver)return;
            if(!Protocol.tokenMatches(localToken,intent.getStringExtra("auth"))){record("Unauthenticated local command ignored");return;}
            if(CANCEL.equals(intent.getAction())){cancelPending("Cancelled — sender armed");return;}
            if(QUEUE.equals(intent.getAction())){
                try{queue(Protocol.destination(intent.getStringExtra("destination")));}
                catch(Exception e){say("Destination rejected — check address¥latitude,longitude format");}
            }
        }
    };
    private void armSender(){
        IntentFilter filter=new IntentFilter();filter.addAction(QUEUE);filter.addAction(CANCEL);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(commands,filter,Context.RECEIVER_EXPORTED);
        else registerReceiver(commands,filter);
        commandRegistered=true;say("Sender armed — waiting for a destination");
    }
    private void stopScan(){
        if(scanning&&scanner!=null)try{scanner.stopScan(scanCallback);}catch(Exception ignored){}
        scanning=false;
    }
    private void cancelPending(String reason){
        pending=false;h.removeCallbacks(expire);closeGatt();stopScan();request=null;say(reason);
    }
    static int configuredTimeout(android.content.SharedPreferences prefs){
        int minutes=prefs.getInt("timeout_minutes",Protocol.DEFAULT_TIMEOUT_MINUTES);
        return Protocol.validTimeout(minutes)?minutes:Protocol.DEFAULT_TIMEOUT_MINUTES;
    }
    private void queue(String destination)throws Exception{
        if(!active||receiver)return;
        int minutes=configuredTimeout(prefs());
        long start=now();
        Protocol.Request next=Protocol.encrypt(pairingKey,destination,System.currentTimeMillis(),minutes);
        if(pending){record("Pending request superseded by newer destination");closeGatt();h.removeCallbacks(expire);}
        request=next;pending=true;messageId=next.wireId;queuedAt=start;
        pendingTimeoutMinutes=minutes;deadline=queuedAt+Protocol.timeoutMillis(minutes);
        attempts=0;lastAttemptAt=0;detectedAt=connectedAt=writeAt=0;
        say("Destination queued — waiting for tablet · timeout "+minutes+" min");
        if(!scanning)startScan();
        h.removeCallbacks(expire);if(pending)h.postDelayed(expire,Math.max(0,deadline-now()));
    }
    private boolean checkPending(){
        if(!active||!pending)return false;
        if(Protocol.expired(now(),deadline)){
            failedAttempts++;cancelPending("Expired — no ACK in "+pendingTimeoutMinutes+" min. Verify navigation or use Wi-Fi backup.");return false;
        }
        return true;
    }
    private final Runnable expire=new Runnable(){
        @Override public void run(){if(checkPending())h.postDelayed(this,Math.max(1,deadline-now()));}
    };
    private void startScan(){
        scanner=adapter.getBluetoothLeScanner();
        if(scanner==null){cancelPending("BLE scanner unavailable — check Bluetooth");return;}
        try{
            ScanSettings.Builder b=new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0);
            if(coded)b.setLegacy(false).setPhy(BluetoothDevice.PHY_LE_CODED);
            else b.setLegacy(true);
            ScanFilter f=new ScanFilter.Builder().setServiceUuid(new ParcelUuid(serviceUuid)).build();
            scanner.startScan(Collections.singletonList(f),b.build(),scanCallback);scanning=true;
        }catch(Exception e){cancelPending("Scan failed: "+e.getClass().getSimpleName());}
    }
    private final ScanCallback scanCallback=new ScanCallback(){
        @Override public void onScanResult(int type,ScanResult result){h.post(()->found(result));}
        @Override public void onBatchScanResults(List<ScanResult> results){h.post(()->{for(ScanResult r:results)found(r);});}
        @Override public void onScanFailed(int error){h.post(()->{if(active&&pending)cancelPending("Scan failed: Android code "+error);});}
    };
    private void found(ScanResult result){
        if(!checkPending()||gatt!=null||now()-lastAttemptAt<1500)return;
        if(coded&&result.getPrimaryPhy()!=BluetoothDevice.PHY_LE_CODED)return;
        if(!result.isConnectable())return;
        detectedAt=now();rssi=result.getRssi();attempts++;lastAttemptAt=now();linkPhy="unknown";connectedAt=writeAt=0;
        say("Tablet detected: "+rssi+" dBm · attempt "+attempts+" · wait "+seconds(detectedAt-queuedAt));
        record("Advertisement PHY: primary="+phy(result.getPrimaryPhy())+" secondary="+phy(result.getSecondaryPhy()));
        try{
            gatt=result.getDevice().connectGatt(this,false,clientCallback,BluetoothDevice.TRANSPORT_LE,
                    coded?BluetoothDevice.PHY_LE_CODED_MASK:BluetoothDevice.PHY_LE_1M_MASK);
            if(gatt==null){retry("connectGatt returned null");return;}
            h.removeCallbacks(watchdog);h.postDelayed(watchdog,10000);
        }catch(Exception e){retry("connect exception "+e);}
    }
    private final Runnable watchdog=()->{if(checkPending()&&gatt!=null)retry("Connection or GATT operation timed out");};
    private void retry(String reason){
        if(!checkPending())return;
        failedAttempts++;closeGatt();lastAttemptAt=now();
        if(active&&pending)say(reason+" — retrying; attempt "+attempts);
    }
    private boolean current(BluetoothGatt g){return checkPending()&&gatt==g;}
    private final BluetoothGattCallback clientCallback=new BluetoothGattCallback(){
        @Override public void onConnectionStateChange(BluetoothGatt g,int result,int state){h.post(()->{
            if(!current(g))return;
            if(result!=BluetoothGatt.GATT_SUCCESS||state==BluetoothProfile.STATE_DISCONNECTED){retry("Disconnected / GATT "+result);return;}
            if(state==BluetoothProfile.STATE_CONNECTED){
                connectedAt=now();record("Connected in "+seconds(connectedAt-detectedAt));
                try{
                    g.readPhy();
                    if(!g.discoverServices())retry("Service discovery rejected");
                }catch(Exception e){retry("Discovery exception "+e);}
            }
        });}
        @Override public void onServicesDiscovered(BluetoothGatt g,int result){h.post(()->{
            if(!current(g))return;
            if(result!=BluetoothGatt.GATT_SUCCESS){retry("Service discovery "+result);return;}
            BluetoothGattService s=g.getService(serviceUuid);
            writeChar=s==null?null:s.getCharacteristic(Protocol.WRITE);
            ackChar=s==null?null:s.getCharacteristic(Protocol.ACK);
            if(writeChar==null||ackChar==null){retry("Test characteristics missing");return;}
            frameIndex=0;writeAt=now();sendFrame(g);
        });}
        @Override public void onCharacteristicWrite(BluetoothGatt g,BluetoothGattCharacteristic c,int result){h.post(()->{
            if(!current(g))return;
            if(!c.getUuid().equals(Protocol.WRITE)||result!=BluetoothGatt.GATT_SUCCESS){retry("Write failed "+result);return;}
            if(request!=null&&++frameIndex<Protocol.count(request.bytes))sendFrame(g);
            else try{if(!g.readCharacteristic(ackChar))retry("ACK read rejected");}catch(Exception e){retry("ACK read exception "+e);}
        });}
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,int result){
            byte[] value=c.getValue();h.post(()->receivedAck(g,c,value,result));
        }
        @Override public void onCharacteristicRead(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] value,int result){byte[] copy=value.clone();h.post(()->receivedAck(g,c,copy,result));}
        @Override public void onPhyRead(BluetoothGatt g,int tx,int rx,int result){h.post(()->{if(current(g)){linkPhy=result==0?phy(tx)+"/"+phy(rx):"unconfirmed";record("Actual link PHY tx="+phy(tx)+" rx="+phy(rx)+" status="+result);}});}
        @Override public void onPhyUpdate(BluetoothGatt g,int tx,int rx,int result){h.post(()->{if(current(g)){linkPhy=result==0?phy(tx)+"/"+phy(rx):"unconfirmed";record("Link PHY update tx="+phy(tx)+" rx="+phy(rx)+" status="+result);}});}
    };
    private void sendFrame(BluetoothGatt g){
        if(!current(g))return;
        try{
            byte[] p=Protocol.frame(request,frameIndex);boolean ok;
            if(Build.VERSION.SDK_INT>=33)ok=g.writeCharacteristic(writeChar,p,BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS;
            else{writeChar.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);writeChar.setValue(p);ok=g.writeCharacteristic(writeChar);}
            if(!ok)retry("Frame "+frameIndex+" rejected");
        }catch(Exception e){retry("Write exception "+e);}
    }
    private void receivedAck(BluetoothGatt g,BluetoothGattCharacteristic c,byte[] data,int result){
        if(!current(g))return;
        try{if(request==null||!c.getUuid().equals(Protocol.ACK)||result!=BluetoothGatt.GATT_SUCCESS||!Protocol.ackMatches(pairingKey,request,data)){retry("ACK missing or incorrect");return;}}catch(Exception e){retry("ACK authentication failed");return;}
        long done=now();pending=false;successes++;
        h.removeCallbacks(expire);
        say("Oil Route handoff ACK #"+successes+" · total "+seconds(done-queuedAt)+" · after detection "+seconds(done-detectedAt)+" · RSSI "+rssi+" dBm");
        record("RESULT | ID "+Integer.toUnsignedString(messageId)+" | queue-to-detect "+seconds(detectedAt-queuedAt)+" | connect "+seconds(connectedAt-detectedAt)+" | discovery "+seconds(writeAt-connectedAt)+" | transfer+ACK "+seconds(done-writeAt)+" | detection-to-ACK "+seconds(done-detectedAt)+" | total "+seconds(done-queuedAt)+" | attempts "+attempts+" | failed attempts session "+failedAttempts+" | PHY "+linkPhy);
        try{
            android.os.Vibrator v=getSystemService(android.os.Vibrator.class);
            if(v!=null&&v.hasVibrator())v.vibrate(VibrationEffect.createOneShot(170,VibrationEffect.DEFAULT_AMPLITUDE));
        }catch(Exception ignored){}
        closeGatt();stopScan();request=null;
    }
    private void closeGatt(){
        h.removeCallbacks(watchdog);
        BluetoothGatt old=gatt;gatt=null;writeChar=null;ackChar=null;
        if(old!=null){try{old.disconnect();}catch(Exception ignored){}try{old.close();}catch(Exception ignored){}}
    }
    @Override public void onDestroy(){
        active=false;pending=false;running=false;currentMode="";h.removeCallbacksAndMessages(null);
        if(commandRegistered){try{unregisterReceiver(commands);}catch(Exception ignored){}commandRegistered=false;}
        closeGatt();
        stopScan();
        if(radioMonitorRegistered){try{unregisterReceiver(radioMonitor);}catch(Exception ignored){}radioMonitorRegistered=false;}
        answerEnsures("ERROR","Bridge stopped before receiver check completed");
        releaseReceiver();
        status="Stopped — "+status;
        record("Session ended · successes "+successes+" · failed attempts "+failedAttempts);
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
