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
    private boolean commandRegistered;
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
    private int messageId,frameIndex,attempts,rssi,successes,failedAttempts;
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
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null){stopSelf();return START_NOT_STICKY;}
        if("STOP".equals(intent.getAction())){say("Stopped by user");stopSelf();return START_NOT_STICKY;}
        if(active)return START_NOT_STICKY;
        String mode=intent.getStringExtra("mode");
        if(!"receive".equals(mode)&&!"send".equals(mode)){stopSelf();return START_NOT_STICKY;}
        receiver="receive".equals(mode);coded=intent.getBooleanExtra("coded",false);
        currentMode=mode;
        active=true;running=true;status="Starting "+(receiver?"receiver":"sender")+"…";
        NotificationChannel channel=new NotificationChannel(CHANNEL,"Bluetooth route bridge",NotificationManager.IMPORTANCE_LOW);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
        try{
            startForeground(101,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            pairingKey=Protocol.decodeKey(getSharedPreferences(PREF,MODE_PRIVATE).getString("pair",""));
            localToken=getSharedPreferences(PREF,MODE_PRIVATE).getString("local","");
            serviceUuid=Protocol.service(pairingKey);
            manager=getSystemService(BluetoothManager.class);adapter=manager==null?null:manager.getAdapter();
            if(adapter==null||!adapter.isEnabled())throw new IllegalStateException("Bluetooth is not enabled");
            if(coded&&(!adapter.isLeCodedPhySupported()||!adapter.isLeExtendedAdvertisingSupported()))throw new IllegalStateException("Coded PHY / extended advertising unavailable");
            record("SESSION "+mode+" | "+Build.MANUFACTURER+" "+Build.MODEL+" | Android "+Build.VERSION.RELEASE+" | "+(coded?"Coded PHY":"standard 1M"));
            if(receiver)startReceiver();else armSender();
        }catch(Exception e){fatal("Start failed: "+e.getMessage());}
        return START_NOT_STICKY;
    }
    private void fatal(String message){say(message);stopSelf();}
    private void startReceiver(){
        advertiser=adapter.getBluetoothLeAdvertiser();
        if(advertiser==null)throw new IllegalStateException("This device cannot advertise BLE");
        server=manager.openGattServer(this,serverCallback);
        if(server==null)throw new IllegalStateException("Unable to open GATT server");
        BluetoothGattService s=new BluetoothGattService(serviceUuid,BluetoothGattService.SERVICE_TYPE_PRIMARY);
        s.addCharacteristic(new BluetoothGattCharacteristic(Protocol.WRITE,BluetoothGattCharacteristic.PROPERTY_WRITE,BluetoothGattCharacteristic.PERMISSION_WRITE));
        s.addCharacteristic(new BluetoothGattCharacteristic(Protocol.ACK,BluetoothGattCharacteristic.PROPERTY_READ,BluetoothGattCharacteristic.PERMISSION_READ));
        if(!server.addService(s))throw new IllegalStateException("GATT service registration rejected");
        h.postDelayed(()->{if(active&&status.startsWith("Starting"))fatal("Receiver startup timed out");},12000);
    }
    private void advertise(){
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
    private final AdvertiseCallback legacyCallback=new AdvertiseCallback(){
        @Override public void onStartSuccess(AdvertiseSettings s){h.post(()->{if(active)say("Receiver ready — standard BLE, advertising");});}
        @Override public void onStartFailure(int e){h.post(()->{if(active)fatal("Advertising failed: "+e);});}
    };
    private final AdvertisingSetCallback extendedCallback=new AdvertisingSetCallback(){
        @Override public void onAdvertisingSetStarted(AdvertisingSet set,int power,int result){h.post(()->{
            if(!active)return;
            if(result==ADVERTISE_SUCCESS)say("Receiver ready — Coded PHY advertising, tx "+power+" dBm");
            else fatal("Coded advertising failed: "+result);
        });}
    };
    private final BluetoothGattServerCallback serverCallback=new BluetoothGattServerCallback(){
        @Override public void onServiceAdded(int result,BluetoothGattService s){h.post(()->{
            if(!active)return;
            if(result!=BluetoothGatt.GATT_SUCCESS){fatal("GATT registration failed: "+result);return;}
            try{advertise();}catch(Exception e){fatal("Advertising failed: "+e.getMessage());}
        });}
        @Override public void onConnectionStateChange(BluetoothDevice device,int result,int state){h.post(()->{
            if(!active)return;
            if(state==BluetoothProfile.STATE_CONNECTED){
                record("Receiver: client connected (GATT "+result+")");
                try{server.readPhy(device);}catch(Exception ignored){}
            }else if(state==BluetoothProfile.STATE_DISCONNECTED){
                assemblies.remove(device.getAddress());
                record("Receiver: client disconnected (GATT "+result+")");
            }
        });}
        @Override public void onPhyRead(BluetoothDevice d,int tx,int rx,int result){h.post(()->{if(active)record("Receiver PHY read: tx="+phy(tx)+" rx="+phy(rx)+" status="+result);});}
        @Override public void onPhyUpdate(BluetoothDevice d,int tx,int rx,int result){h.post(()->{if(active)record("Receiver PHY update: tx="+phy(tx)+" rx="+phy(rx)+" status="+result);});}
        @Override public void onCharacteristicWriteRequest(BluetoothDevice d,int request,BluetoothGattCharacteristic c,boolean prepared,boolean response,int offset,byte[] value){
            byte[] copy=value==null?null:value.clone();
            h.post(()->{
                if(!active||server==null)return;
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
            if(!active||server==null)return;
            try{
                Assembly a=assemblies.get(d.getAddress());
                if(c.getUuid().equals(Protocol.ACK)&&offset==0&&a!=null&&a.ack!=null){
                    boolean accepted=server.sendResponse(d,request,BluetoothGatt.GATT_SUCCESS,0,a.ack);
                    record("ACK response "+(accepted?"queued":"rejected")+" for ID "+Integer.toUnsignedString(a.id));
                }else server.sendResponse(d,request,BluetoothGatt.GATT_FAILURE,0,null);
            }catch(Exception e){record("ACK response error: "+e);}
        });}
    };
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
            String v=String.valueOf(e.getValue());try{if(Long.parseLong(v.substring(2))<nowWall-600000L)clean.remove(e.getKey());}catch(Exception ignored){}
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
    private void queue(String destination)throws Exception{
        if(!active||receiver)return;
        Protocol.Request next=Protocol.encrypt(pairingKey,destination,System.currentTimeMillis());
        if(pending){record("Pending request superseded by newer destination");closeGatt();h.removeCallbacks(expire);}
        request=next;pending=true;messageId=next.wireId;queuedAt=now();deadline=queuedAt+Protocol.TTL;
        attempts=0;lastAttemptAt=0;detectedAt=connectedAt=writeAt=0;
        say("Destination queued — waiting for tablet");
        if(!scanning)startScan();
        h.removeCallbacks(expire);h.postDelayed(expire,Protocol.TTL);
    }
    private final Runnable expire=()->{
        if(active&&pending){failedAttempts++;cancelPending("Expired — no ACK in 5 minutes. Verify navigation or use Wi-Fi backup.");}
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
        if(!active||!pending||gatt!=null||now()>deadline||now()-lastAttemptAt<1500)return;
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
    private final Runnable watchdog=()->{if(active&&gatt!=null&&pending)retry("Connection or GATT operation timed out");};
    private void retry(String reason){
        failedAttempts++;closeGatt();lastAttemptAt=now();
        if(active&&pending)say(reason+" — retrying; attempt "+attempts);
    }
    private boolean current(BluetoothGatt g){return active&&pending&&gatt==g;}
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
        if(advertiser!=null){
            try{if(coded)advertiser.stopAdvertisingSet(extendedCallback);else advertiser.stopAdvertising(legacyCallback);}catch(Exception ignored){}
        }
        if(server!=null){try{server.close();}catch(Exception ignored){}server=null;}
        assemblies.clear();
        status="Stopped — "+status;
        record("Session ended · successes "+successes+" · failed attempts "+failedAttempts);
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
