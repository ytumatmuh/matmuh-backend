package com.matmuh.matmuhsite.business.constants;

import com.matmuh.matmuhsite.core.dtos.cms.response.CollectionSchema;
import com.matmuh.matmuhsite.core.dtos.cms.response.ChoiceSource;
import com.matmuh.matmuhsite.core.dtos.cms.response.FieldDefinition;
import com.matmuh.matmuhsite.entities.cms.FieldType;

import java.time.DayOfWeek;
import java.util.Arrays;
import java.util.List;

public final class StaffCollectionSchema {

    private StaffCollectionSchema() {}

    public static final String KEY = "staff";
    public static final String SLUG_SOURCE_FIELD = "lastName";
    public static final String DISPLAY_NAME = "Personel";
    public static final String DISPLAY_FIELD = "fullName";

    public static final String FIELD_FIRST_NAME = "firstName";
    public static final String FIELD_LAST_NAME = "lastName";
    public static final String FIELD_ACADEMIC_TITLE = "academicTitle";
    public static final String FIELD_EMAIL = "email";
    public static final String FIELD_AVESIS_LINK = "avesisLink";
    public static final String FIELD_GROUPS = "groups";
    public static final String FIELD_OFFICE_HOURS = "officeHours";

    private static final String[] DAY_OPTIONS =
            Arrays.stream(DayOfWeek.values()).map(Enum::name).toArray(String[]::new);

    private static final List<FieldDefinition> OFFICE_HOUR_FIELDS = List.of(
            FieldDefinition.requiredSelect("dayOfWeek", "Gün", ChoiceSource.ofValues(DAY_OPTIONS)),
            FieldDefinition.required("startTime", FieldType.SHORT_TEXT, "Başlangıç Saati")
                    .withHelp("HH:mm biçiminde, ör. 10:00."),
            FieldDefinition.required("endTime", FieldType.SHORT_TEXT, "Bitiş Saati")
                    .withHelp("HH:mm biçiminde, ör. 12:00."),
            FieldDefinition.of("description", FieldType.SHORT_TEXT, "Açıklama")
                    .withHelp("Opsiyonel not, ör. Ofis D-105 veya randevulu."),
            FieldDefinition.of("descriptionEn", FieldType.SHORT_TEXT, "Açıklama (İngilizce)")
    );

    public static final CollectionSchema SCHEMA = new CollectionSchema(List.of(
            FieldDefinition.readOnly("rawName", FieldType.SHORT_TEXT, "Ham ad")
                    .asSortable()
                    .withHelp("İçe aktarmada gelen ham ad; editörden değiştirilmez."),
            FieldDefinition.required(FIELD_FIRST_NAME, FieldType.SHORT_TEXT, "Ad").asFilterable().asSortable(),
            FieldDefinition.required(FIELD_LAST_NAME, FieldType.SHORT_TEXT, "Soyad").asFilterable().asSortable(),
            FieldDefinition.readOnly(DISPLAY_FIELD, FieldType.SHORT_TEXT, "Ad Soyad")
                    .asComputed()
                    .withHelp("Unvan, ad ve soyaddan oluşur."),
            FieldDefinition.required(FIELD_GROUPS, FieldType.STRING_ARRAY, "Kategori")
                    .withSource(ListChoices.STAFF_GROUPS)
                    .asFilterable()
                    .withHelp(ListChoices.help(ListChoices.STAFF_GROUPS,
                            "Birden fazla yazabilirsiniz; bölüm başkanı hem Yönetim hem Akademik Kadro altında listelenir.")),
            FieldDefinition.of("role", FieldType.SHORT_TEXT, "Görev / Rol")
                    .asSortable()
                    .withHelp("Yönetim kartlarında adın altında görünür, ör. Bölüm Başkanı."),
            FieldDefinition.of("roleEn", FieldType.SHORT_TEXT, "Görev / Rol (İngilizce)")
                    .asSortable()
                    .withHelp("İngilizce sayfada adın altında görünür, ör. Head of Department. Boşsa Türkçesi gösterilir."),
            FieldDefinition.of(FIELD_ACADEMIC_TITLE, FieldType.SHORT_TEXT, "Akademik Ünvan").asFilterable().asSortable(),
            FieldDefinition.of(FIELD_EMAIL, FieldType.SHORT_TEXT, "E-posta").asFilterable().asSortable(),
            FieldDefinition.of("phone", FieldType.SHORT_TEXT, "Telefon").asSortable(),
            FieldDefinition.of("office", FieldType.SHORT_TEXT, "Ofis").asSortable(),
            FieldDefinition.of("photo", FieldType.IMAGE, "Fotoğraf")
                    .withHelp("Boş bırakılırsa ad-soyad baş harfleri gösterilir."),
            FieldDefinition.of(FIELD_AVESIS_LINK, FieldType.URL, "AVESİS").asFilterable(),
            FieldDefinition.of(FIELD_OFFICE_HOURS, FieldType.OBJECT_ARRAY, "Görüşme Saatleri")
                    .withItemFields(OFFICE_HOUR_FIELDS)
                    .withHelp("Haftalık ofis görüşme saatleri. Başlangıç saati bitişten önce olmalı.")
    ));
}
