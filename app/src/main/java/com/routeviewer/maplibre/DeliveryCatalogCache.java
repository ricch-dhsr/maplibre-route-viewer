package com.routeviewer.maplibre;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.function.Consumer;

/** One process-wide catalog, with coalesced background loading and detachable consumers. */
final class DeliveryCatalogCache<T> {
    interface Backend<T> {
        String stamp(String source) throws Exception;
        T load(String source) throws Exception;
        default void event(String message) {}
    }
    interface Subscription { void cancel(); }
    private final Backend<T> backend;
    private final ExecutorService worker;
    private final Executor dispatch;
    private final List<Waiter> waiters=new ArrayList<>();
    private String source,stamp;
    private boolean configured,enabled;
    private long generation;
    private T value;
    private Future<?> inFlight;

    DeliveryCatalogCache(Backend<T> backend,ExecutorService worker,Executor dispatch){
        this.backend=backend;this.worker=worker;this.dispatch=dispatch;
    }
    private final class Waiter implements Subscription {
        private Consumer<T> callback;
        Waiter(Consumer<T> callback){this.callback=callback;}
        public void cancel(){synchronized(DeliveryCatalogCache.this){callback=null;waiters.remove(this);}}
        void deliver(long id,T result){
            dispatch.execute(()->{
                Consumer<T> target;
                synchronized(DeliveryCatalogCache.this){
                    target=id==generation?callback:null;callback=null;
                }
                if(target!=null)target.accept(result);
            });
        }
    }
    synchronized Subscription request(String selected,boolean useDb,Consumer<T> callback){
        if(!configured||enabled!=useDb||!Objects.equals(source,selected)){
            invalidate();configured=true;enabled=useDb;source=selected;
        }
        Waiter waiter=new Waiter(callback);
        if(!enabled){if(callback!=null)waiter.deliver(generation,null);return waiter;}
        if(callback!=null)waiters.add(waiter);
        if(inFlight==null){
            long id=generation;
            T previous=value;String previousStamp=stamp;
            inFlight=worker.submit(()->load(id,selected,previous,previousStamp));
        }
        return waiter;
    }
    synchronized void refresh(String selected,boolean useDb){
        invalidate();configured=true;enabled=useDb;source=selected;
        request(selected,useDb,null);
    }
    private void invalidate(){
        generation++;
        if(inFlight!=null)inFlight.cancel(true);
        inFlight=null;value=null;stamp=null;
        for(Waiter w:waiters)w.callback=null;
        waiters.clear();
    }
    private void load(long id,String selected,T previous,String previousStamp){
        T result=null;String currentStamp=null;
        try{
            String before=backend.stamp(selected);
            if(previous!=null&&Objects.equals(before,previousStamp)){
                result=previous;currentStamp=before;backend.event("Cached catalog reused");
            }else{
                long start=System.nanoTime();
                backend.event("Loading catalog");
                T loaded=backend.load(selected);
                String after=backend.stamp(selected);
                if(!Objects.equals(before,after))throw new IllegalStateException("Snapshot changed during load");
                result=loaded;currentStamp=after;
                backend.event("Catalog load completed in "+((System.nanoTime()-start)/1000000)+" ms");
            }
        }catch(Exception e){
            backend.event("Catalog unavailable: "+e.getClass().getSimpleName());
        }
        List<Waiter> ready;
        synchronized(this){
            if(id!=generation)return;
            inFlight=null;value=result;stamp=currentStamp;
            ready=new ArrayList<>(waiters);waiters.clear();
        }
        for(Waiter w:ready)w.deliver(id,result);
    }
}
