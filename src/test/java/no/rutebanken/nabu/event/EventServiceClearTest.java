package no.rutebanken.nabu.event;

import jakarta.persistence.EntityManager;
import no.rutebanken.nabu.BaseIntegrationTest;
import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.domain.event.JobState;
import no.rutebanken.nabu.domain.event.Notification;
import no.rutebanken.nabu.domain.event.NotificationType;
import no.rutebanken.nabu.domain.event.TimeTableAction;
import no.rutebanken.nabu.repository.EventRepository;
import no.rutebanken.nabu.repository.NotificationRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class EventServiceClearTest extends BaseIntegrationTest {

    private static final long PROVIDER_ID = 259L;
    private static final long OTHER_PROVIDER_ID = 255L;
    private static final String REFERENTIAL = "remi41";

    @Autowired
    private EventService eventService;

    @Autowired
    private EventRepository eventRepository;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private EntityManager entityManager;

    private final Instant now = Instant.now();

    @Test
    void oldJobIsRemovedWithAllItsEvents() {
        Instant start = daysAgo(100);
        JobEvent transfer = save(event("import-1", PROVIDER_ID, TimeTableAction.FILE_TRANSFER.name(), start));
        save(event("import-1", PROVIDER_ID, TimeTableAction.FILE_CLASSIFICATION.name(), start.plusSeconds(5)));
        save(event("import-1", PROVIDER_ID, TimeTableAction.IMPORT.name(), start.plusSeconds(10)));
        save(event("import-1", PROVIDER_ID, TimeTableAction.VALIDATION_LEVEL_1.name(), start.plusSeconds(200)));
        save(event("import-1", PROVIDER_ID, "BUILD_MAP_MATCHING", start.plusSeconds(300)));
        notificationRepository.save(new Notification("user", NotificationType.WEB, transfer));

        clear(60, 0);

        assertThat(remainingCorrelationIds()).isEmpty();
        assertThat(notificationRepository.findAll()).isEmpty();
    }

    @Test
    void mostRecentJobsAreKeptEvenIfOld() {
        for (int i = 1; i <= 5; i++) {
            saveImport("import-" + i, PROVIDER_ID, daysAgo(400 - i * 50));
        }

        clear(60, 2);

        assertThat(remainingCorrelationIds()).containsExactlyInAnyOrder("import-4", "import-5");
    }

    @Test
    void recentJobsAreNeverRemoved() {
        saveImport("old", PROVIDER_ID, daysAgo(100));
        saveImport("recent-1", PROVIDER_ID, daysAgo(10));
        saveImport("recent-2", PROVIDER_ID, daysAgo(5));

        clear(60, 0);

        assertThat(remainingCorrelationIds()).containsExactlyInAnyOrder("recent-1", "recent-2");
    }

    @Test
    void jobsAreKeptPerProvider() {
        saveImport("provider-import-old", PROVIDER_ID, daysAgo(300));
        saveImport("other-import-1", OTHER_PROVIDER_ID, daysAgo(200));
        saveImport("other-import-2", OTHER_PROVIDER_ID, daysAgo(100));

        clear(60, 1);

        assertThat(remainingCorrelationIds()).containsExactlyInAnyOrder("provider-import-old", "other-import-2");
    }

    @Test
    void jobsAreKeptPerKind() {
        saveImport("import-old", PROVIDER_ID, daysAgo(300));
        save(event("export-1", PROVIDER_ID, TimeTableAction.EXPORT_NETEX.name(), daysAgo(200)));
        save(event("export-2", PROVIDER_ID, TimeTableAction.EXPORT_NETEX.name(), daysAgo(100)));
        save(event("validation-1", PROVIDER_ID, TimeTableAction.VALIDATION_LEVEL_1.name(), daysAgo(150)));

        clear(60, 1);

        assertThat(remainingCorrelationIds()).containsExactlyInAnyOrder("import-old", "export-2", "validation-1");
    }

    @Test
    void neptuneExportsAreKeptSeparatelyFromGtfsExports() {
        save(exportEvent("neptune-old", "neptune", daysAgo(300)));
        save(exportEvent("gtfs-1", "gtfs", daysAgo(200)));
        save(exportEvent("gtfs-2", "gtfs", daysAgo(100)));

        clear(60, 1);

        assertThat(remainingCorrelationIds()).containsExactlyInAnyOrder("neptune-old", "gtfs-2");
    }

    @Test
    void thSmJobsAreKeptPerJobType() {
        save(event("validation-1", null, TimeTableAction.VALIDATION_LEVEL_1.name(), daysAgo(50), "tec"));
        save(event("generation-1", null, EventService.TH_SM_GENERATION, daysAgo(300), "tec"));
        save(event("generation-2", null, EventService.TH_SM_GENERATION, daysAgo(200), "tec"));
        save(event("integration-1", null, EventService.TH_SM_INTEGRATION, daysAgo(250), "tec"));

        clear(60, 1);

        assertThat(remainingCorrelationIds()).containsExactlyInAnyOrder("validation-1", "generation-2", "integration-1");
    }

    @Test
    void jobsWithoutProviderAreGroupedByReferential() {
        save(event("ref-a-1", null, TimeTableAction.VALIDATION_LEVEL_1.name(), daysAgo(200), "ref-a"));
        save(event("ref-a-2", null, TimeTableAction.VALIDATION_LEVEL_1.name(), daysAgo(100), "ref-a"));
        save(event("ref-b-1", null, TimeTableAction.VALIDATION_LEVEL_1.name(), daysAgo(300), "ref-b"));

        clear(60, 1);

        assertThat(remainingCorrelationIds()).containsExactlyInAnyOrder("ref-a-2", "ref-b-1");
    }

    private void saveImport(String correlationId, Long providerId, Instant start) {
        save(event(correlationId, providerId, TimeTableAction.FILE_TRANSFER.name(), start));
        save(event(correlationId, providerId, TimeTableAction.IMPORT.name(), start.plusSeconds(10)));
        save(event(correlationId, providerId, "BUILD_MAP_MATCHING", start.plusSeconds(300)));
    }

    private void clear(int keepDays, int keepJobs) {
        entityManager.flush();
        eventService.clearByDaysOrNumberEvents(keepDays, keepJobs);
        entityManager.clear();
    }

    private Set<String> remainingCorrelationIds() {
        List<JobEvent> events = eventRepository.findTimetableJobEvents(null, null, null, null, null, null, null);
        return events.stream().map(JobEvent::getCorrelationId).collect(Collectors.toSet());
    }

    private JobEvent save(JobEvent event) {
        return eventRepository.save(event);
    }

    private JobEvent event(String correlationId, Long providerId, String action, Instant time) {
        return event(correlationId, providerId, action, time, REFERENTIAL);
    }

    private JobEvent event(String correlationId, Long providerId, String action, Instant time, String referential) {
        return new JobEvent(JobEvent.JobDomain.TIMETABLE.name(), "gtfs.zip", providerId, null, action, JobState.OK, correlationId, time, referential, null, false);
    }

    private JobEvent exportEvent(String correlationId, String type, Instant time) {
        JobEvent event = event(correlationId, PROVIDER_ID, TimeTableAction.EXPORT.name(), time);
        event.setType(type);
        return event;
    }

    private Instant daysAgo(int days) {
        return now.minus(days, ChronoUnit.DAYS);
    }
}
