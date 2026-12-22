package com.matmuh.matmuhsite.webAPI.controllers;

import com.matmuh.matmuhsite.business.abstracts.UsageService;
import com.matmuh.matmuhsite.business.constants.UsageMessages;
import com.matmuh.matmuhsite.core.dtos.usage.response.UsageSummaryDto;
import com.matmuh.matmuhsite.core.helpers.MessageResolver;
import com.matmuh.matmuhsite.core.utilities.results.DataResult;
import com.matmuh.matmuhsite.core.utilities.results.SuccessDataResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Usage", description = "Kullanım özeti")
@RestController
@RequestMapping("api/usage-summary")
public class UsageController {

    private final UsageService usageService;
    private final MessageResolver messageResolver;

    public UsageController(UsageService usageService, MessageResolver messageResolver) {
        this.usageService = usageService;
        this.messageResolver = messageResolver;
    }

    @Operation(summary = "Kullanım özeti",
            description = "Yalnız toplu sayılar; kişi bilgisi içermez. students: okulun Microsoft hesabıyla açılmış, ADMIN/EDITOR "
                    + "rolü olmayan hesaplar. activeUsers: son 7/30 günde en az bir kez giriş yapan veya oturumu yenilenen "
                    + "tekil kullanıcı. newUsersByWeek: son 12 hafta (pazartesi, Europe/Istanbul; son hafta sürüyor), ilk giriş "
                    + "haftasına göre. signInDataSince: giriş verisinin başladığı an, öncesi bilinmez (ADMIN).")
    @GetMapping
    public ResponseEntity<DataResult<UsageSummaryDto>> getSummary() {
        return ResponseEntity.ok(new SuccessDataResult<>(usageService.getSummary(),
                messageResolver.resolve(UsageMessages.SUMMARY_FETCHED), HttpStatus.OK));
    }
}
