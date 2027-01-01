package com.routeviewer.maplibre;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.TimeUnit;

public final class DeliveryCatalogCacheTest {
    // Deterministic worker and UI queues model lifecycle races without sleeps or Android.
    private static final class Worker extends AbstractExecutorService {
        final Queue<Runnable> queue=new ArrayDeque<>();
        boolean stopped;
        public void execute(Runnable r){queue.add(r);}
        public void shutdown(){stopped=true;}
        public List<Runnable> shutdownNow(){stopped=true;return Collections.emptyList();}
        public boolean isShutdown(){return stopped;}
        public boolean isTerminated(){return stopped&&queue.isEmpty();}
        public boolean awaitTermination(long t,TimeUnit u){return isTerminated();}
        void run(){while(!queue.isEmpty())queue.remove().run();}
    }
    private static final class Source implements DeliveryCatalogCache.Backend<String> {
        int loads;
        String revision="first";
        boolean fail,changeDuringLoad;
        public String stamp(String source){return revision;}
        public String load(String source)throws IOException{
            loads++;
            if(fail)throw new IOException("unavailable");
            String result=source+"/"+revision+"/"+loads;
            if(changeDuringLoad)revision="newer";
            return result;
        }
    }
    private static void eq(Object expected,Object actual){
        if(!java.util.Objects.equals(expected,actual))throw new AssertionError("Expected "+expected+", got "+actual);
    }
    public static void main(String[] args){
        Source backend=new Source();Worker worker=new Worker();
        Queue<Runnable> ui=new ArrayDeque<>();
        DeliveryCatalogCache<String> cache=new DeliveryCatalogCache<>(backend,worker,ui::add);
        List<String> hits=new ArrayList<>();
        cache.request("local",true,null); // startup prewarm
        DeliveryCatalogCache.Subscription closed=cache.request("local",true,v->{throw new AssertionError("Closed dialog received callback");});
        closed.cancel();
        cache.request("local",true,hits::add);
        eq(1,worker.queue.size());
        worker.run();eq(0,hits.size());ui.remove().run();
        eq(Arrays.asList("local/first/1"),hits);eq(1,backend.loads);
        cache.request("local",true,hits::add);worker.run();ui.remove().run();
        eq("local/first/1",hits.get(1));eq(1,backend.loads);
        backend.revision="changed";
        cache.request("local",true,hits::add);worker.run();ui.remove().run();
        eq("local/changed/2",hits.get(2));eq(2,backend.loads);
        // Explicit refresh of the same URI reloads even if metadata is unchanged.
        cache.refresh("local",true);
        cache.request("local",true,hits::add);worker.run();ui.remove().run();
        eq("local/changed/3",hits.get(3));eq(3,backend.loads);
        // Already-posted stale result is suppressed when the file selection changes.
        cache.request("local",true,v->{throw new AssertionError("Stale callback");});
        worker.run();eq(1,ui.size());
        cache.refresh("other",true);cache.request("other",true,hits::add);worker.run();
        while(!ui.isEmpty())ui.remove().run();
        eq("other/changed/4",hits.get(4));eq(4,backend.loads);
        // Closing alone does not cancel the shared warmup; disabling does.
        cache.refresh("other",true);
        cache.request("other",true,v->{throw new AssertionError("Disabled callback");});
        cache.refresh(null,false);
        worker.run();eq(4,backend.loads);
        cache.request(null,false,hits::add);ui.remove().run();eq(null,hits.get(5));
        // Missing file failures are not permanently cached.
        backend.fail=true;cache.request(null,true,hits::add);worker.run();ui.remove().run();eq(null,hits.get(6));
        backend.fail=false;cache.request(null,true,hits::add);worker.run();ui.remove().run();eq("null/changed/6",hits.get(7));
        // Reject a file changed during loading, retry from the latest stamp.
        cache.refresh(null,true);backend.changeDuringLoad=true;
        cache.request(null,true,hits::add);worker.run();ui.remove().run();eq(null,hits.get(8));
        backend.changeDuringLoad=false;cache.request(null,true,hits::add);worker.run();ui.remove().run();eq("null/newer/8",hits.get(9));
        // Drop a callback after the load completes but before main-thread delivery.
        DeliveryCatalogCache.Subscription posted=cache.request(null,true,v->{throw new AssertionError("Dismissed dialog");});
        worker.run();posted.cancel();ui.remove().run();
        eq(8,backend.loads);
        System.out.println("DeliveryCatalogCacheTest passed");
    }
}
