// Search-only subset of OsmAnd public AIDL V2; explicit original ordinal.
package net.osmand.aidlapi;
import net.osmand.aidlapi.search.SearchParams;
import net.osmand.aidlapi.IOsmAndAidlCallback;
interface IOsmAndAidlInterface {
    boolean search(in SearchParams params, IOsmAndAidlCallback callback) = 41;
}
