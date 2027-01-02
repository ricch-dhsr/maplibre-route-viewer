package com.orangeoil.importtest;
public final class AutoOpenRulesTest {
    static void check(boolean yes,String test) {if(!yes) throw new AssertionError(test);}
    private static boolean eligible(String source,String channel,String name,boolean ongoing,boolean summary,boolean indeterminate,int progress,int max,String creator,boolean activity,boolean immutable) {
        return AutoOpenRules.eligible(source,channel,name,ongoing,summary,indeterminate,progress,max,creator,activity,immutable);
    }
    public static void main(String[] args) {
        String g=AutoOpenRules.GMAIL,c=AutoOpenRules.COMPLETE_CHANNEL,n="notify copy.oilroute";
        check(eligible(g,c,n,false,false,false,0,0,g,true,true),"actual Samsung metadata");
        check(eligible(g,c,"monthly.OILDB",false,false,false,100,100,g,true,true),"database");
        check(!eligible(g,"some_other_channel",n,false,false,false,0,0,g,true,true),"wrong channel");
        check(!eligible("other.app",c,n,false,false,false,0,0,g,true,true),"wrong source");
        check(!eligible(g,c,n,false,false,false,0,0,"other.app",true,true),"wrong creator");
        check(!eligible(g,c,n,false,false,false,0,0,g,false,true),"not activity");
        check(!eligible(g,c,n,false,false,false,0,0,g,true,false),"mutable");
        check(!eligible(g,c,n,true,false,false,0,0,g,true,true),"ongoing");
        check(!eligible(g,c,n,false,true,false,0,0,g,true,true),"summary");
        check(!eligible(g,c,n,false,false,true,0,0,g,true,true),"indeterminate");
        check(!eligible(g,c,n,false,false,false,1,100,g,true,true),"partial");
        check(!eligible(g,c,n+".exe",false,false,false,0,0,g,true,true),"disguised ext");
        check(!AutoOpenRules.validFilename("../a.oilroute"),"path");
        check(!AutoOpenRules.validFilename("file.zip"),"zip");
        check(AutoOpenRules.validFilename("a.oildb"),"short valid db name");
        check(!AutoOpenRules.validFilename("note.oilroute\n"),"newline");
        check(AutoOpenRules.sameAttachment(n,n),"exact");
        check(AutoOpenRules.sameAttachment(n,"notify copy (1).oilroute"),"download duplicate suffix");
        check(!AutoOpenRules.sameAttachment(n,"another.oilroute"),"unrelated handoff");
        System.out.println("Auto-open eligibility and correlation tests passed");
    }
}
