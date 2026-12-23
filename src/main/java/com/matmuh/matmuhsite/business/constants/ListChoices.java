package com.matmuh.matmuhsite.business.constants;

import com.matmuh.matmuhsite.core.dtos.cms.response.ChoiceSource;
import com.matmuh.matmuhsite.core.dtos.cms.response.ChoiceSource.Choice;
import com.matmuh.matmuhsite.entities.DegreeLevel;
import com.matmuh.matmuhsite.entities.InstructionLanguage;
import com.matmuh.matmuhsite.entities.StaffGroup;

// Panel liste alanını serbest metin çizer; editör kodu değil sitede gördüğü adı yazar.
// Adlar sitedeki sekme ve etiketlerle aynı kalmalı. İki anlama gelebilen kısaltma eklenmez.
public final class ListChoices {

    private ListChoices() {}

    public static final ChoiceSource STAFF_GROUPS = ChoiceSource.ofChoices(
            Choice.of(StaffGroup.MANAGEMENT, "Yönetim"),
            Choice.of(StaffGroup.ACADEMIC, "Akademik Kadro", "Akademik"),
            Choice.of(StaffGroup.TEACHING_AND_RESEARCH, "Öğretim & Araştırma Gör.",
                    "Öğretim & Araştırma", "Öğretim & Araştırma Görevlisi",
                    "Öğretim Görevlisi", "Öğretim Gör.", "Öğr. Gör.",
                    "Araştırma Görevlisi", "Araştırma Gör.", "Araş. Gör.", "Arş. Gör."),
            Choice.of(StaffGroup.ADMINISTRATIVE, "İdari Personel", "İdari"));

    public static final ChoiceSource LANGUAGES = ChoiceSource.ofChoices(
            Choice.of(InstructionLanguage.TURKISH, "Türkçe"),
            Choice.of(InstructionLanguage.ENGLISH, "İngilizce"));

    public static final ChoiceSource DEGREE_LEVELS = ChoiceSource.ofChoices(
            Choice.of(DegreeLevel.UNDERGRADUATE, "Lisans"),
            Choice.of(DegreeLevel.MASTERS, "Yüksek Lisans"),
            Choice.of(DegreeLevel.DOCTORATE, "Doktora"));

    public static String help(ChoiceSource source, String rest) {
        var names = String.join(", ", source.names());
        return "Şunlardan birini yazıp Enter'a basın: " + names + (names.endsWith(".") ? " " : ". ") + rest;
    }
}
