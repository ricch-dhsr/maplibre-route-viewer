package com.orangeoil.blediagnostic;
public class ProtocolTest {
    public static void main(String[] args){
        int[] ids={0,1,-1,123456789,Integer.MIN_VALUE};
        for(int id:ids){
            for(int i=0;i<Protocol.COUNT;i++){
                byte[] f=Protocol.frame(id,i);
                if(!Protocol.validFrame(f)||f.length>20||Protocol.id(f)!=id)throw new AssertionError("frame");
                f[6]^=1;
                if(Protocol.validFrame(f))throw new AssertionError("bad frame accepted");
            }
            if(!Protocol.ackMatches(Protocol.ack(id),id)||Protocol.ackMatches(Protocol.ack(id),id+1))throw new AssertionError("ACK");
        }
        if(Protocol.service("1234").equals(Protocol.service("1235")))throw new AssertionError("test code");
        System.out.println("Protocol tests passed.");
    }
}
