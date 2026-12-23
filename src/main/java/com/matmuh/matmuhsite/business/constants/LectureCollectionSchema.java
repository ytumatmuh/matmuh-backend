package com.matmuh.matmuhsite.business.constants;

import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionSchema;
import com.matmuh.matmuhsite.core.dtos.cms.response.ChoiceSource;
import com.matmuh.matmuhsite.core.dtos.cms.response.FieldDefinition;
import com.matmuh.matmuhsite.entities.LectureCategory;
import com.matmuh.matmuhsite.entities.LectureType;
import com.matmuh.matmuhsite.entities.cms.FieldType;

import java.util.Arrays;
import java.util.List;

public final class LectureCollectionSchema {

    private LectureCollectionSchema() {}

    public static final String KEY = "lectures";
    public static final String SLUG_SOURCE_FIELD = "code";
    public static final String DISPLAY_NAME = "Dersler";
    public static final String DISPLAY_FIELD = "name";

    public static final String FIELD_TERM = "term";
    public static final String FIELD_SEMESTER = "semester";
    public static final String FIELD_CODE = "code";
    public static final String FIELD_DEGREE_LEVELS = "degreeLevels";
    public static final String FIELD_LANGUAGES = "languages";
    public static final String FIELD_TYPE = "type";
    public static final String FIELD_CATEGORY = "category";

    private static final String[] TYPE_OPTIONS =
            Arrays.stream(LectureType.values()).map(Enum::name).toArray(String[]::new);

    private static final String[] CATEGORY_OPTIONS =
            Arrays.stream(LectureCategory.values()).map(Enum::name).toArray(String[]::new);

    private static final List<FieldDefinition> SYLLABUS_FIELDS = List.of(
            FieldDefinition.required("week", FieldType.NUMBER, "Hafta"),
            FieldDefinition.required("topic", FieldType.LONG_TEXT, "Konu"),
            FieldDefinition.of("topicEn", FieldType.LONG_TEXT, "Konu (İngilizce)")
    );

    private static final List<FieldDefinition> STAFF_FIELDS = List.of(
            FieldDefinition.of("firstName", FieldType.SHORT_TEXT, "Ad"),
            FieldDefinition.of("lastName", FieldType.SHORT_TEXT, "Soyad"),
            FieldDefinition.of("academicTitle", FieldType.SHORT_TEXT, "Unvan"),
            FieldDefinition.of("email", FieldType.SHORT_TEXT, "E-posta"),
            FieldDefinition.of("office", FieldType.SHORT_TEXT, "Ofis"),
            FieldDefinition.of("avesisLink", FieldType.URL, "AVESİS")
    );

    public static final CollectionSchema SCHEMA = new CollectionSchema(List.of(
            FieldDefinition.required("name", FieldType.SHORT_TEXT, "Ders adı").asSortable(),
            FieldDefinition.of("nameEn", FieldType.SHORT_TEXT, "Ders adı (İngilizce)")
                    .asSortable()
                    .withHelp("İngilizce sayfada görünen ad. Boş bırakılırsa Türkçe ad gösterilir."),
            FieldDefinition.required(FIELD_CODE, FieldType.SHORT_TEXT, "Ders kodu")
                    .asFilterable()
                    .asSortable()
                    .withHelp("Sayfa adresi bu koddan üretilir. Filtre olarak kullanıldığında ad, kod ve içerikte arama yapar."),
            FieldDefinition.of(FIELD_LANGUAGES, FieldType.STRING_ARRAY, "Eğitim dili")
                    .withSource(ListChoices.LANGUAGES)
                    .asFilterable()
                    .withHelp(ListChoices.help(ListChoices.LANGUAGES, "Ders iki dilde veriliyorsa ikisini de yazın.")),
            FieldDefinition.of("about", FieldType.LONG_TEXT, "Ders içeriği"),
            FieldDefinition.of("aboutEn", FieldType.LONG_TEXT, "Ders içeriği (İngilizce)")
                    .withHelp("Boş bırakılırsa İngilizce sayfada Türkçe içerik gösterilir."),
            FieldDefinition.of("gradingPolicy", FieldType.LONG_TEXT, "Değerlendirme"),
            FieldDefinition.of("gradingPolicyEn", FieldType.LONG_TEXT, "Değerlendirme (İngilizce)"),
            FieldDefinition.of("resources", FieldType.LONG_TEXT, "Kaynaklar"),
            FieldDefinition.of("resourcesEn", FieldType.LONG_TEXT, "Kaynaklar (İngilizce)"),
            FieldDefinition.of(FIELD_DEGREE_LEVELS, FieldType.STRING_ARRAY, "Öğrenim düzeyi")
                    .withSource(ListChoices.DEGREE_LEVELS)
                    .asFilterable()
                    .withHelp(ListChoices.help(ListChoices.DEGREE_LEVELS,
                            "Birden fazla yazabilirsiniz; lisansüstü seçmeli dersler hem Yüksek Lisans hem Doktora içindir. Boş bırakılırsa ders kodundan belirlenir.")),
            FieldDefinition.select(FIELD_TYPE, "Ders türü", ChoiceSource.ofValues(TYPE_OPTIONS))
                    .asFilterable()
                    .asSortable()
                    .withHelp("Müfredatta zorunlu ve seçmeli bloklarını ayırmak için kullanılır. Bir ders seçmeli bir slota eklendiğinde boşsa otomatik Seçmeli olur."),
            FieldDefinition.select(FIELD_CATEGORY, "Ders kategorisi", ChoiceSource.ofValues(CATEGORY_OPTIONS))
                    .asFilterable()
                    .asSortable()
                    .withHelp("YÖK ders kategorisi; kategori bazlı kredi dağılımı buradan çıkarılır."),
            FieldDefinition.of(FIELD_TERM, FieldType.NUMBER, "Yarıyıl").asFilterable().asSortable(),
            FieldDefinition.select(FIELD_SEMESTER, "Dönem", ChoiceSource.ofValues("FALL", "SPRING", "SUMMER"))
                    .asFilterable()
                    .asSortable(),
            FieldDefinition.of("syllabus", FieldType.OBJECT_ARRAY, "Haftalık program")
                    .withItemFields(SYLLABUS_FIELDS)
                    .withHelp("Her satır bir haftanın konusu. Hafta numarasına göre sıralı döner."),
            FieldDefinition.of("midtermWeight", FieldType.NUMBER, "Vize ağırlığı (%)").asSortable(),
            FieldDefinition.of("finalWeight", FieldType.NUMBER, "Final ağırlığı (%)").asSortable(),
            FieldDefinition.of("theoryHours", FieldType.NUMBER, "Teori saati").asSortable(),
            FieldDefinition.of("practiceHours", FieldType.NUMBER, "Uygulama saati").asSortable(),
            FieldDefinition.of("labHours", FieldType.NUMBER, "Laboratuvar saati").asSortable(),
            FieldDefinition.of("weeklyHours", FieldType.NUMBER, "Haftalık saat (toplam)")
                    .asSortable()
                    .withHelp("Boş bırakılırsa teori + uygulama + laboratuvar toplamından hesaplanır."),
            FieldDefinition.of("localCredit", FieldType.NUMBER, "Yerel kredi").asSortable(),
            FieldDefinition.of("ects", FieldType.NUMBER, "AKTS").asSortable(),
            FieldDefinition.of("bolognaLink", FieldType.URL, "Bologna sayfası"),
            FieldDefinition.of("notesLink", FieldType.URL, "Not bağlantısı"),
            FieldDefinition.of("noteCount", FieldType.NUMBER, "Not sayısı")
                    .asComputed()
                    .withHelp("Onaylanmış ders notu sayısı. Otomatik hesaplanır."),
            FieldDefinition.of("electiveGroupCount", FieldType.NUMBER, "Seçmeli grup sayısı")
                    .asComputed()
                    .withHelp("Bu dersin seçenek olarak yer aldığı seçmeli slot sayısı. Ders türü Seçmeli ise burası 0 olmamalı."),
            FieldDefinition.of("statisticsTermCount", FieldType.NUMBER, "İstatistik dönem sayısı")
                    .asComputed()
                    .withHelp("Sınav istatistiği bulunan dönem sayısı. Otomatik hesaplanır."),
            FieldDefinition.of("staff", FieldType.OBJECT_ARRAY, "Personel")
                    .asReadOnly()
                    .withItemFields(STAFF_FIELDS)
                    .withHelp("Personel ataması dönem kayıtlarından gelir. Düzenlemek için Dönem Kayıtları koleksiyonunu açın.")
    ));
}
