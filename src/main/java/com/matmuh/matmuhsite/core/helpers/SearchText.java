package com.matmuh.matmuhsite.core.helpers;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// Panelin arama kutusu: her kelime kaydın metninde bir yerde geçmeli; harf büyüklüğü ve Türkçe harf fark etmez.
// Sorgu tarafı (words) ve kolon tarafı (FOLDED_START/MATCHES) aynı harf tablosunu kullanır.
public final class SearchText {

    private SearchText() {}

    public static final String FOLDED_START = "lower(translate(concat_ws(' ', ";
    public static final String MATCHES = "), '" + SlugGenerator.TURKISH_LETTERS + "', '" + SlugGenerator.PLAIN_LETTERS
            + "')) LIKE ALL (string_to_array(:words, ' '))";

    private static final List<UUID> NOTHING = List.of(new UUID(0, 0));

    // ids hiçbir zaman boş değildir: IN () bağlanamaz.
    public record Hits(boolean searched, Collection<UUID> ids) {}

    public static Hits find(String search, Function<String, List<UUID>> finder) {
        var words = words(search);
        if (words == null) {
            return new Hits(false, NOTHING);
        }
        var ids = finder.apply(words);
        return new Hits(true, ids.isEmpty() ? NOTHING : ids);
    }

    static String words(String search) {
        if (search == null) {
            return null;
        }
        var words = Arrays.stream(SlugGenerator.foldLetters(Normalizer.normalize(search, Normalizer.Form.NFC))
                        .split("[\\s\\p{Cntrl}]+"))
                .filter(word -> !word.isBlank())
                .distinct()
                .map(word -> "%" + word.replaceAll("([\\\\%_])", "\\\\$1") + "%")
                .collect(Collectors.joining(" "));
        return words.isEmpty() ? null : words;
    }
}
