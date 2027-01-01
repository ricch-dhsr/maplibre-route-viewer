package com.orangeoil.blebridge;
public class ReceiverPolicyTest {
    public static void main(String[] args){
        check(ReceiverPolicy.Decision.WAIT_BLUETOOTH,false,false,true,true,false);
        check(ReceiverPolicy.Decision.HEALTHY,true,false,true,true,false);
        check(ReceiverPolicy.Decision.HEALTHY,true,false,true,true,true);
        check(ReceiverPolicy.Decision.WAIT_START,true,true,false,true,false);
        check(ReceiverPolicy.Decision.START,true,false,false,false,false);
        check(ReceiverPolicy.Decision.START,true,false,true,false,false);
        check(ReceiverPolicy.Decision.WAIT_CONNECTED,true,false,false,true,true);
        check(ReceiverPolicy.Decision.START,true,false,false,true,false);
        System.out.println("Receiver health policy tests passed");
    }
    static void check(ReceiverPolicy.Decision d,boolean on,boolean starting,boolean ready,boolean resources,boolean clients){
        if(ReceiverPolicy.decide(on,starting,ready,resources,clients)!=d)throw new AssertionError(d);
    }
}
