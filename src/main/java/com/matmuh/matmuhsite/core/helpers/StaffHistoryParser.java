package com.matmuh.matmuhsite.core.helpers;

import com.matmuh.matmuhsite.business.constants.CommonMessages;
import com.matmuh.matmuhsite.core.exceptions.BusinessRuleException;
import com.matmuh.matmuhsite.entities.StaffHistory;

public final class StaffHistoryParser {

    public static final String PARAMETER = "history";

    private StaffHistoryParser() {}

    // Parametre yoksa hiçbir kaydı düşürmeyen seçenek geçerli.
    public static StaffHistory parse(String value) {
        if (value == null) {
            return StaffHistory.KEEP;
        }
        return switch (value) {
            case "keep" -> StaffHistory.KEEP;
            case "delete" -> StaffHistory.DELETE;
            default -> throw new BusinessRuleException(CommonMessages.PARAMETER_VALUE_INVALID,
                    PARAMETER, value, "keep, delete");
        };
    }
}
