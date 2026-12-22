package com.matmuh.matmuhsite.business.concretes;

import com.matmuh.matmuhsite.business.abstracts.UsageService;
import com.matmuh.matmuhsite.business.constants.AnnouncementCollectionSchema;
import com.matmuh.matmuhsite.business.constants.NewsCollectionSchema;
import com.matmuh.matmuhsite.core.dtos.usage.response.UsageSummaryDto;
import com.matmuh.matmuhsite.core.dtos.usage.response.UsageSummaryDto.ActiveUsers;
import com.matmuh.matmuhsite.core.dtos.usage.response.UsageSummaryDto.EnrollmentUsage;
import com.matmuh.matmuhsite.core.dtos.usage.response.UsageSummaryDto.LectureNoteUsage;
import com.matmuh.matmuhsite.core.dtos.usage.response.UsageSummaryDto.UserCount;
import com.matmuh.matmuhsite.core.dtos.usage.response.UsageSummaryDto.WeeklyNewUsers;
import com.matmuh.matmuhsite.dataAccess.abstracts.UsageDao;
import com.matmuh.matmuhsite.dataAccess.abstracts.UsageDao.UserCounts;
import com.matmuh.matmuhsite.dataAccess.abstracts.UsageDao.WeeklyCounts;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.matmuh.matmuhsite.core.utilities.schema.SystemUserSeed.SYSTEM_USER_ID;

@Service
public class UsageManager implements UsageService {

    private static final int WEEKS = 12;

    // Prod konteyneri UTC'de koşuyor; hafta sınırı sunucunun değil okulun saatine göre.
    private static final ZoneId ZONE = ZoneId.of("Europe/Istanbul");

    private final UsageDao usageDao;

    public UsageManager(UsageDao usageDao) {
        this.usageDao = usageDao;
    }

    @Override
    @Transactional(readOnly = true)
    public UsageSummaryDto getSummary() {
        var now = Instant.now();
        var notes = usageDao.countLectureNotes();

        return new UsageSummaryDto(
                toDto(usageDao.countRegistered(SYSTEM_USER_ID)),
                new ActiveUsers(activeWithin(now, 7), activeWithin(now, 30)),
                usageDao.findFirstSignInTime(),
                newUsersByWeek(now),
                new LectureNoteUsage(notes.getPending(), notes.getApproved(), notes.getRejected(), notes.getViews(),
                        toDto(usageDao.countNoteUploaders(SYSTEM_USER_ID))),
                new EnrollmentUsage(usageDao.countEnrollments(SYSTEM_USER_ID),
                        toDto(usageDao.countEnrolledUsers(SYSTEM_USER_ID))),
                usageDao.countPublished(AnnouncementCollectionSchema.KEY),
                usageDao.countPublished(NewsCollectionSchema.KEY));
    }

    private UserCount activeWithin(Instant now, int days) {
        return toDto(usageDao.countSignedInSince(SYSTEM_USER_ID, now.minus(Duration.ofDays(days))));
    }

    private List<WeeklyNewUsers> newUsersByWeek(Instant now) {
        var firstWeek = LocalDate.ofInstant(now, ZONE)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .minusWeeks(WEEKS - 1);
        var counts = usageDao.countFirstSignInsByWeek(SYSTEM_USER_ID, firstWeek.atStartOfDay(ZONE).toInstant(), ZONE.getId())
                .stream()
                .collect(Collectors.toMap(WeeklyCounts::getWeekStart, Function.identity()));

        return IntStream.range(0, WEEKS)
                .mapToObj(firstWeek::plusWeeks)
                .map(week -> {
                    var count = counts.get(week);
                    return count == null
                            ? new WeeklyNewUsers(week, 0, 0)
                            : new WeeklyNewUsers(week, count.getTotal(), count.getStudents());
                })
                .toList();
    }

    private UserCount toDto(UserCounts counts) {
        return new UserCount(counts.getTotal(), counts.getStudents());
    }
}
