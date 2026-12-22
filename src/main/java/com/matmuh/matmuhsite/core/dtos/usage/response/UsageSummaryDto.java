package com.matmuh.matmuhsite.core.dtos.usage.response;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record UsageSummaryDto(
        UserCount registeredUsers,
        ActiveUsers activeUsers,
        Instant signInDataSince,
        List<WeeklyNewUsers> newUsersByWeek,
        LectureNoteUsage lectureNotes,
        EnrollmentUsage enrollments,
        long publishedAnnouncements,
        long publishedNews) {

    public record UserCount(long total, long students) {}

    public record ActiveUsers(UserCount last7Days, UserCount last30Days) {}

    public record WeeklyNewUsers(LocalDate weekStart, long total, long students) {}

    public record LectureNoteUsage(long pending, long approved, long rejected, long views, UserCount uploaders) {}

    public record EnrollmentUsage(long total, UserCount enrolledUsers) {}
}
