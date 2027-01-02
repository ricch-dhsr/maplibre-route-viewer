package com.orangeoil.blebridge;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.*;
import javax.crypto.spec.*;
import java.util.*;

final class Protocol {
    static final UUID WRITE = UUID.fromString("41da09b2-90ce-4f28-826d-512fcc1678d0");
    static final UUID ACK = UUID.fromString("41da09b3-90ce-4f28-826d-512fcc1678d0");
    static final int DATA=14,MAX_DEST=512,MAX_FRAMES=41;
    static final int DEFAULT_TIMEOUT_MINUTES=5, MIN_TIMEOUT_MINUTES=1, MAX_TIMEOUT_MINUTES=120;
    static final long MAX_TTL=MAX_TIMEOUT_MINUTES*60000L;
    static final long FUTURE_CLOCK_TOLERANCE=30000L, PAST_CLOCK_TOLERANCE=10000L;
    // Receipt timestamps can precede creation timestamps within clock tolerance.
    static final long HISTORY_RETENTION=MAX_TTL+FUTURE_CLOCK_TOLERANCE+PAST_CLOCK_TOLERANCE+20000L;
    static boolean validTimeout(int minutes){return minutes>=MIN_TIMEOUT_MINUTES&&minutes<=MAX_TIMEOUT_MINUTES;}
    static long timeoutMillis(int minutes){
        if(!validTimeout(minutes))throw new IllegalArgumentException("Timeout must be 1–120 minutes");
        return minutes*60000L;
    }
    static boolean expired(long elapsedNow,long deadline){return elapsedNow>=deadline;}
    static boolean historyExpired(long received,long wallNow){return received<wallNow-HISTORY_RETENTION;}
    static final SecureRandom RANDOM=new SecureRandom();
    static String newKey(){byte[] b=new byte[16];RANDOM.nextBytes(b);return hex(b);}
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format(Locale.US,"%02x",x&255));return s.toString();}
    static byte[] decodeKey(String s){
        if(s==null||!s.matches("[0-9a-fA-F]{32}")) throw new IllegalArgumentException("Pairing key must be 32 hexadecimal characters");
        byte[] b=new byte[16];for(int i=0;i<16;i++)b[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);
        return b;
    }
    private static byte[] mac(byte[] key,byte[] value) throws GeneralSecurityException {
        Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));return m.doFinal(value);
    }
    static UUID service(byte[] key) throws GeneralSecurityException {
        byte[] h=mac(key,"OilRoute BLE service v2".getBytes(StandardCharsets.UTF_8));
        ByteBuffer b=ByteBuffer.wrap(h);return new UUID(b.getLong(),b.getLong());
    }
    static String destination(String value){
        if(value==null||value.getBytes(StandardCharsets.UTF_8).length>MAX_DEST)throw new IllegalArgumentException("Destination missing or too long");
        int split=value.lastIndexOf('¥');if(split<=0||value.substring(0,split).trim().isEmpty())throw new IllegalArgumentException("Expected address¥latitude,longitude");
        String[] xy=value.substring(split+1).trim().split(",",-1);
        if(xy.length!=2)throw new IllegalArgumentException("Invalid coordinates");
        double lat=Double.parseDouble(xy[0].trim()),lon=Double.parseDouble(xy[1].trim());
        if(!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)throw new IllegalArgumentException("Invalid coordinates");
        if(value.indexOf('\0')>=0||value.indexOf('\n')>=0||value.indexOf('\r')>=0)throw new IllegalArgumentException("Invalid destination characters");
        return value;
    }
    static final class Request {
        final int wireId;
        final byte[] bytes;
        Request(int i,byte[] b){wireId=i;bytes=b;}
    }
    static final class Decoded {
        final UUID id;
        final long time;
        final int timeoutMinutes;
        final String destination;
        Decoded(UUID i,long t,int m,String d){id=i;time=t;timeoutMinutes=m;destination=d;}
    }
    static Request encrypt(byte[] key,String dest,long timestamp) throws Exception {
        return encrypt(key,dest,timestamp,DEFAULT_TIMEOUT_MINUTES);
    }
    static Request encrypt(byte[] key,String dest,long timestamp,int minutes) throws Exception {
        timeoutMillis(minutes);
        byte[] text=destination(dest).getBytes(StandardCharsets.UTF_8);
        UUID id=UUID.randomUUID();int wire=RANDOM.nextInt();
        byte[] nonce=new byte[12];RANDOM.nextBytes(nonce);
        // The original five-minute format is unchanged. Other timeouts add an
        // authenticated NUL marker (forbidden in valid legacy destinations) and a minute byte.
        boolean extended=minutes!=DEFAULT_TIMEOUT_MINUTES;
        ByteBuffer payload=ByteBuffer.allocate(24+text.length+(extended?2:0));
        payload.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).putLong(timestamp);
        if(extended)payload.put((byte)0).put((byte)minutes);
        byte[] plain=payload.put(text).array();
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.ENCRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,nonce));
        c.updateAAD(ByteBuffer.allocate(5).put((byte)2).putInt(wire).array());
        byte[] enc=c.doFinal(plain);
        return new Request(wire,ByteBuffer.allocate(nonce.length+enc.length).put(nonce).put(enc).array());
    }
    static Decoded decrypt(byte[] key,int wire,byte[] bytes,long now) throws Exception {
        if(bytes.length<53||bytes.length>MAX_DEST+54)throw new IllegalArgumentException("Invalid payload length");
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,new SecretKeySpec(key,"AES"),new GCMParameterSpec(128,bytes,0,12));
        c.updateAAD(ByteBuffer.allocate(5).put((byte)2).putInt(wire).array());
        ByteBuffer b=ByteBuffer.wrap(c.doFinal(bytes,12,bytes.length-12));
        UUID id=new UUID(b.getLong(),b.getLong());long timestamp=b.getLong();
        int minutes=DEFAULT_TIMEOUT_MINUTES;
        if(b.hasRemaining()&&b.get(b.position())==0){
            if(b.remaining()<3)throw new IllegalArgumentException("Invalid timeout extension");
            b.get();minutes=b.get()&255;
        }
        long ttl=timeoutMillis(minutes);
        if(timestamp>now+FUTURE_CLOCK_TOLERANCE||timestamp<now-ttl-PAST_CLOCK_TOLERANCE)throw new IllegalArgumentException("Expired request / device clocks differ");
        if(b.remaining()>MAX_DEST)throw new IllegalArgumentException("Destination too long");
        byte[] txt=new byte[b.remaining()];b.get(txt);String d=destination(new String(txt,StandardCharsets.UTF_8));
        return new Decoded(id,timestamp,minutes,d);
    }
    static int count(byte[] b){return (b.length+DATA-1)/DATA;}
    static byte[] frame(Request r,int n){
        int count=count(r.bytes);if(n<0||n>=count)throw new IllegalArgumentException();
        int size=Math.min(DATA,r.bytes.length-n*DATA);
        return ByteBuffer.allocate(6+size).putInt(r.wireId).put((byte)count).put((byte)n).put(r.bytes,n*DATA,size).array();
    }
    static int id(byte[] frame){return ByteBuffer.wrap(frame).getInt();}
    static boolean validFrame(byte[] b){
        if(b==null||b.length<7||b.length>20)return false;
        int c=b[4]&255,n=b[5]&255;
        return c>=4&&c<=MAX_FRAMES&&n<c&&(n==c-1||b.length==20);
    }
    static byte[] ack(byte[] key,int id,byte[] encrypted) throws GeneralSecurityException {
        byte[] digest=MessageDigest.getInstance("SHA-256").digest(encrypted);
        byte[] h=mac(key,ByteBuffer.allocate(1+4+32).put((byte)0x41).putInt(id).put(digest).array());
        return ByteBuffer.allocate(20).putInt(id).put(h,0,16).array();
    }
    static boolean ackMatches(byte[] key,Request r,byte[] value)throws GeneralSecurityException {
        return value!=null&&MessageDigest.isEqual(ack(key,r.wireId,r.bytes),value);
    }
    static boolean tokenMatches(String expected,String supplied){
        return supplied!=null&&expected!=null&&MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),supplied.getBytes(StandardCharsets.UTF_8));
    }
}
