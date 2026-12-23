package com.matmuh.matmuhsite.core.dtos.cms.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.matmuh.matmuhsite.core.helpers.SlugGenerator;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// names ve codesByWord panele gitmez: SDK'nın tanımadığı alanlar.
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ChoiceSource(String kind, List<String> values, String collection,
                           @JsonIgnore List<String> names, @JsonIgnore Map<String, String> codesByWord) {

    public static final String STATIC = "static";
    public static final String COLLECTION = "collection";

    public record Choice(String code, String name, List<String> shortForms) {
        public static Choice of(Enum<?> code, String name, String... shortForms) {
            return new Choice(code.name(), name, List.of(shortForms));
        }
    }

    public static ChoiceSource ofValues(String... values) {
        return new ChoiceSource(STATIC, List.of(values), null, List.of(values), Map.of());
    }

    public static ChoiceSource ofChoices(Choice... choices) {
        var codesByWord = new HashMap<String, String>();
        for (var choice : choices) {
            Stream.concat(Stream.of(choice.code(), choice.name()), choice.shortForms().stream()).forEach(word -> {
                var previous = codesByWord.put(fold(word), choice.code());
                if (previous != null && !previous.equals(choice.code())) {
                    throw new IllegalArgumentException("'" + word + "' means both " + previous + " and " + choice.code());
                }
            });
        }
        return new ChoiceSource(STATIC, Arrays.stream(choices).map(Choice::code).toList(), null,
                Arrays.stream(choices).map(Choice::name).toList(), Map.copyOf(codesByWord));
    }

    public static ChoiceSource ofCollection(String collectionKey) {
        return new ChoiceSource(COLLECTION, null, collectionKey, null, null);
    }

    public boolean pointsToCollection() {
        return COLLECTION.equals(kind);
    }

    public String codeOf(String word) {
        return values.contains(word) ? word : codesByWord.get(fold(word));
    }

    // Klavyeden ayrışık (NFD) gelen harfler de eşleşsin diye önce NFC.
    private static String fold(String word) {
        return Arrays.stream(SlugGenerator.slugify(Normalizer.normalize(word, Normalizer.Form.NFC)).split("-"))
                .filter(part -> !part.equals("ve"))
                .collect(Collectors.joining());
    }
}
