package daoha.top.domain.studioai;

import java.util.List;

/** Only a search term explicitly entered by the owner leaves the writing desk. */
public interface StudioWebSearch {
    record Hit(String title, String url, String description) {}
    List<Hit> search(String keyword, boolean pictures);

    static String requested(String text) {
        String line = text.lines().findFirst().orElse("").strip();
        for (String prefix : List.of("/联网 ", "联网搜索：", "联网搜索:")) {
            if (line.startsWith(prefix)) {
                String query=line.substring(prefix.length()).strip();
                if (!query.isBlank() && query.length()<=100) return query;
            }
        }
        return null;
    }
}
