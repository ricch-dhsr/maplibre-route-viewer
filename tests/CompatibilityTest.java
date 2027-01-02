package com.orangeoil.blebridge;
public class CompatibilityTest {
 public static void main(String[] args)throws Exception{
  byte[] key=Protocol.decodeKey(Protocol.newKey()); long t=System.currentTimeMillis(); String d="Example¥42.1,-72.2";
  LegacyProtocol.Request old=LegacyProtocol.encrypt(key,d,t);
  if(!Protocol.decrypt(key,old.wireId,old.bytes,t).destination.equals(d))throw new AssertionError();
  Protocol.Request standard=Protocol.encrypt(key,d,t,5);
  if(!LegacyProtocol.decrypt(key,standard.wireId,standard.bytes,t).destination.equals(d))throw new AssertionError();
  if(!LegacyProtocol.ackMatches(key,old,Protocol.ack(key,old.wireId,old.bytes)))throw new AssertionError();
  if(!Protocol.ackMatches(key,standard,LegacyProtocol.ack(key,standard.wireId,standard.bytes)))throw new AssertionError();
  Protocol.Request longer=Protocol.encrypt(key,d,t,15);
  try{LegacyProtocol.decrypt(key,longer.wireId,longer.bytes,t);throw new AssertionError();}catch(IllegalArgumentException expected){}
  if(!Protocol.decrypt(key,longer.wireId,longer.bytes,t+600000).destination.equals(d))throw new AssertionError();
  System.out.println("Legacy/new default interoperability and extended TTL confirmed");
 }
}
