package net.osmand.aidlapi;
import net.osmand.aidlapi.search.SearchResult;
interface IOsmAndAidlCallback {
    void onSearchComplete(in List<SearchResult> resultSet) = 0;
}
