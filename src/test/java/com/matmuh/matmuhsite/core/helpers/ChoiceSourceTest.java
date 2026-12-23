package com.matmuh.matmuhsite.core.helpers;

import com.matmuh.matmuhsite.business.constants.ListChoices;
import com.matmuh.matmuhsite.core.dtos.cms.response.ChoiceSource;
import com.matmuh.matmuhsite.core.dtos.cms.response.FieldDefinition;
import com.matmuh.matmuhsite.entities.DegreeLevel;
import com.matmuh.matmuhsite.entities.InstructionLanguage;
import com.matmuh.matmuhsite.entities.StaffGroup;
import com.matmuh.matmuhsite.entities.cms.FieldType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChoiceSourceTest {

    private final JsonMapper mapper = JsonMapper.builder().build();

    // pointsToCollection() bir kez isCollection() adındaydı ve Jackson onu
    // `collection` alanı sanıp koleksiyon adını true/false ile ezdi.
    @Test
    void collectionSourceKeepsItsTargetOnTheWire() {
        var json = mapper.writeValueAsString(ChoiceSource.ofCollection("staff"));

        assertTrue(json.contains("\"collection\":\"staff\""), json);
        assertFalse(json.contains("true"), json);
    }

    @Test
    void staticSourceOmitsTheCollectionKey() {
        var json = mapper.writeValueAsString(ChoiceSource.ofValues("FALL", "SPRING"));

        assertTrue(json.contains("\"kind\":\"static\""), json);
        assertFalse(json.contains("collection"), json);
    }

    @Test
    void selectCarriesItsSource() {
        var field = FieldDefinition.select("semester", "Dönem", ChoiceSource.ofValues("FALL"));

        assertEquals(FieldType.SELECT, field.type());
        assertEquals("static", field.source().kind());
    }

    // Panel yalnız kind + values bekler; adlar ve sözlük sunucuda kalır.
    @Test
    void namedChoicesLookLikePlainValuesOnTheWire() {
        assertEquals("{\"kind\":\"static\",\"values\":[\"TURKISH\",\"ENGLISH\"]}",
                mapper.writeValueAsString(ListChoices.LANGUAGES));
        assertEquals(mapper.writeValueAsString(ChoiceSource.ofValues("TURKISH", "ENGLISH")),
                mapper.writeValueAsString(ListChoices.LANGUAGES));
    }

    @Test
    void everyCodeHasAName() {
        assertEquals(names(StaffGroup.values()), ListChoices.STAFF_GROUPS.values());
        assertEquals(names(InstructionLanguage.values()), ListChoices.LANGUAGES.values());
        assertEquals(names(DegreeLevel.values()), ListChoices.DEGREE_LEVELS.values());
    }

    @ParameterizedTest
    @CsvSource({"MANAGEMENT,YÖNETİM", "MANAGEMENT,yonetim", "ACADEMIC,academic", "ACADEMIC,  akademik   KADRO ",
            "ACADEMIC,AKADEMIK", "ACADEMIC,AkademikKadro", "TEACHING_AND_RESEARCH,Öğretim & Araştırma Gör.",
            "TEACHING_AND_RESEARCH,öğretim ve araştırma gör", "TEACHING_AND_RESEARCH,Öğretim&Araştırma Görevlisi",
            "TEACHING_AND_RESEARCH,ARAŞTIRMA GÖREVLİSİ", "TEACHING_AND_RESEARCH,ogretim gorevlisi",
            "TEACHING_AND_RESEARCH,Arş. Gör.", "TEACHING_AND_RESEARCH,teaching and research",
            "ADMINISTRATIVE,idari", "ADMINISTRATIVE,IDARI PERSONEL"})
    void acceptsTheWordsOfTheSite(String code, String word) {
        assertEquals(code, ListChoices.STAFF_GROUPS.codeOf(word));
        assertEquals(code, ListChoices.STAFF_GROUPS.codeOf(Normalizer.normalize(word, Normalizer.Form.NFD)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "ve", "&", "Hoca", "Öğretim", "Araştırma", "Personel", "Kadro", "Akademik Personel",
            "Akademik, İdari"})
    void refusesUnknownAndAmbiguousWords(String word) {
        assertNull(ListChoices.STAFF_GROUPS.codeOf(word));
    }

    @Test
    void graduateMeansTwoLevelsSoItIsRefused() {
        assertNull(ListChoices.DEGREE_LEVELS.codeOf("Lisansüstü"));
        assertEquals("UNDERGRADUATE", ListChoices.DEGREE_LEVELS.codeOf("lisans"));
        assertEquals("MASTERS", ListChoices.DEGREE_LEVELS.codeOf("yüksek lisans"));
    }

    @Test
    void aWordWithTwoMeaningsCannotBeDeclared() {
        assertThrows(IllegalArgumentException.class, () -> ChoiceSource.ofChoices(
                ChoiceSource.Choice.of(DegreeLevel.MASTERS, "Yüksek Lisans", "Lisansüstü"),
                ChoiceSource.Choice.of(DegreeLevel.DOCTORATE, "Doktora", "LISANSUSTU")));
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }
}
