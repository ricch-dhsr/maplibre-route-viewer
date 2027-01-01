package com.orangeoil.blediagnostic;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

final class Protocol {
    static final byte[] PAYLOAD = "DIAGNOSTIC ONLY|Test destination|42.12345,-72.12345".getBytes(StandardCharsets.UTF_8);
    static final UUID WRITE = UUID.fromString("41da09a2-90ce-4f28-826d-512fcc1678d0");
    static final UUID ACK = UUID.fromString("41da09a3-90ce-4f28-826d-512fcc1678d0");
    static UUID service(String code) { return UUID.nameUUIDFromBytes(("orange-oil-ble-test-v1:"+code).getBytes(StandardCharsets.UTF_8)); }
    static final int DATA = 14;
    static final int COUNT = (PAYLOAD.length + DATA - 1) / DATA;
    static byte[] frame(int id, int index) {
        int n = Math.min(DATA, PAYLOAD.length - index * DATA);
        return ByteBuffer.allocate(6+n).putInt(id).put((byte) COUNT).put((byte) index).put(PAYLOAD,index*DATA,n).array();
    }
    static int id(byte[] frame) { return ByteBuffer.wrap(frame).getInt(); }
    static byte[] ack(int id) { return ByteBuffer.allocate(5).put((byte) 0x41).putInt(id).array(); }
    static boolean ackMatches(byte[] value,int id) { return Arrays.equals(value,ack(id)); }
    static boolean validFrame(byte[] bytes) {
        if (bytes==null || bytes.length<7 || bytes.length>20 || (bytes[4]&255)!=COUNT) return false;
        int i=bytes[5]&255;
        if(i>=COUNT) return false;
        return Arrays.equals(bytes,frame(id(bytes),i));
    }
}
