package com.orangeoil.blebridge;
import java.io.*;
import java.util.*;
public class ProtocolTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void rejects(Runnable r){try{r.run();throw new AssertionError("expected failure");}catch(IllegalArgumentException expected){}}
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
        System.out.println("BLE bridge protocol tests passed");
    }
}
