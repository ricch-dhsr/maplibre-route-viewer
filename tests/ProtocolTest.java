package com.orangeoil.blebridge;
import java.io.*;
import java.util.*;
public class ProtocolTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void rejects(Runnable r){try{r.run();throw new AssertionError("expected failure");}catch(IllegalArgumentException expected){}}
    static void rejectsDecrypt(byte[] key,Protocol.Request req,long now)throws Exception{
        try{Protocol.decrypt(key,req.wireId,req.bytes,now);throw new AssertionError("expected rejection");}catch(IllegalArgumentException expected){}
    }
    static void checkFraming(Protocol.Request req)throws Exception{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        check(Protocol.count(req.bytes)<=Protocol.MAX_FRAMES);
        for(int i=0;i<Protocol.count(req.bytes);i++){
            byte[] f=Protocol.frame(req,i);check(Protocol.validFrame(f)&&Protocol.id(f)==req.wireId);out.write(f,6,f.length-6);
        }
        check(Arrays.equals(out.toByteArray(),req.bytes));
    }
    public static void main(String[] args)throws Exception{
        byte[] key=Protocol.decodeKey(Protocol.newKey()),other=Protocol.decodeKey(Protocol.newKey());
        check(!Protocol.service(key).equals(Protocol.service(other)));
        String d="Example test address / Apt. 2, MA¥42.12345,-72.12345";
        long t=System.currentTimeMillis();Protocol.Request req=Protocol.encrypt(key,d,t);
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        for(int i=0;i<Protocol.count(req.bytes);i++){
            byte[] f=Protocol.frame(req,i);check(Protocol.validFrame(f)&&Protocol.id(f)==req.wireId);out.write(f,6,f.length-6);
        }
        check(Arrays.equals(out.toByteArray(),req.bytes));
        check(Protocol.decrypt(key,req.wireId,out.toByteArray(),t).destination.equals(d));
        check(Protocol.ackMatches(key,req,Protocol.ack(key,req.wireId,req.bytes)));
        check(!Protocol.ackMatches(other,req,Protocol.ack(key,req.wireId,req.bytes)));
        try{Protocol.decrypt(other,req.wireId,req.bytes,t);throw new AssertionError("wrong key");}catch(javax.crypto.AEADBadTagException expected){}
        byte[] tamper=req.bytes.clone();tamper[tamper.length-1]^=1;
        try{Protocol.decrypt(key,req.wireId,tamper,t);throw new AssertionError("tamper");}catch(javax.crypto.AEADBadTagException expected){}
        try{Protocol.decrypt(key,req.wireId,req.bytes,t+400000);throw new AssertionError("stale");}catch(IllegalArgumentException expected){}
        rejects(()->Protocol.destination("42.1,-72.2"));
        rejects(()->Protocol.destination("Invalid¥NaN,17"));
        rejects(()->Protocol.destination("Invalid¥999,17"));
        rejects(()->Protocol.destination("Invalid¥42.1,-72.2\n"));
        // Five minutes must use exactly the original encrypted plaintext format.
        check(req.bytes.length==52+d.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
        check(Protocol.decrypt(key,req.wireId,req.bytes,t).timeoutMinutes==5);
        for(int minutes:new int[]{1,5,6,15,30,120}){
            Protocol.Request extended=Protocol.encrypt(key,d,t,minutes);
            long ttl=minutes*60000L;
            check(Protocol.timeoutMillis(minutes)==ttl);
            checkFraming(extended);
            check(Protocol.decrypt(key,extended.wireId,extended.bytes,t+ttl-1).timeoutMinutes==minutes);
            check(Protocol.decrypt(key,extended.wireId,extended.bytes,t+ttl+10000).destination.equals(d));
            rejectsDecrypt(key,extended,t+ttl+10001);
            rejectsDecrypt(key,extended,t-30001);
            check(Protocol.decrypt(key,extended.wireId,extended.bytes,t-30000).destination.equals(d));
            check(Protocol.ackMatches(key,extended,Protocol.ack(key,extended.wireId,extended.bytes)));
            byte[] corrupt=extended.bytes.clone();corrupt[corrupt.length-1]^=1;
            try{Protocol.decrypt(key,extended.wireId,corrupt,t);throw new AssertionError("tamper");}catch(javax.crypto.AEADBadTagException expected){}
            check(!Protocol.expired(ttl-1,ttl)&&Protocol.expired(ttl,ttl)&&Protocol.expired(ttl+1,ttl));
        }
        rejects(()->Protocol.timeoutMillis(0));rejects(()->Protocol.timeoutMillis(121));rejects(()->Protocol.timeoutMillis(-1));
        check(!Protocol.validTimeout(0)&&Protocol.validTimeout(1)&&Protocol.validTimeout(120)&&!Protocol.validTimeout(121));
        String suffix="¥42,-72";
        String max="a".repeat(Protocol.MAX_DEST-suffix.getBytes(java.nio.charset.StandardCharsets.UTF_8).length)+suffix;
        Protocol.Request maxReq=Protocol.encrypt(key,max,t,120);
        check(maxReq.bytes.length==Protocol.MAX_DEST+54);checkFraming(maxReq);
        check(Protocol.decrypt(key,maxReq.wireId,maxReq.bytes,t).destination.equals(max));
        check(!Protocol.historyExpired(t,t+600001));
        check(!Protocol.historyExpired(t,t+Protocol.MAX_TTL+40000));
        check(!Protocol.historyExpired(t,t+Protocol.HISTORY_RETENTION));
        check(Protocol.historyExpired(t,t+Protocol.HISTORY_RETENTION+1));
        System.out.println("BLE bridge protocol, timeout, compatibility, framing and replay retention tests passed");
    }
}
