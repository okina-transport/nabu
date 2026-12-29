/*
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved by
 * the European Commission - subsequent versions of the EUPL (the "Licence");
 * You may not use this work except in compliance with the Licence.
 * You may obtain a copy of the Licence at:
 *
 *   https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the Licence is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the Licence for the specific language governing permissions and
 * limitations under the Licence.
 */

package no.rutebanken.nabu.event;

import com.google.common.collect.Lists;
import no.rutebanken.nabu.domain.event.Event;
import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.domain.event.JobState;
import no.rutebanken.nabu.domain.event.TimeTableAction;
import no.rutebanken.nabu.repository.EventRepository;
import no.rutebanken.nabu.repository.JobEventSummary;
import no.rutebanken.nabu.repository.NotificationRepository;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

@Service
@Transactional
public class EventService {

    private static final Logger logger = LoggerFactory.getLogger(EventService.class);
    public static final int MAX_DELETE_BATCH_SIZE = 10_000;
    public static final String TH_SM_GENERATION = "TH_SM_GENERATION";
    public static final String TH_SM_INTEGRATION = "TH_SM_INTEGRATION";

    private final EventRepository eventRepository;

    private final NotificationRepository notificationRepository;

    private final List<EventHandler> eventHandlers;

    public EventService(EventRepository eventRepository, NotificationRepository notificationRepository, List<EventHandler> eventHandlers) {
        this.eventRepository = eventRepository;
        this.notificationRepository = notificationRepository;
        this.eventHandlers = eventHandlers;
    }


    public List<JobEvent> findTimetableJobEvents(List<Long> providerIds, Instant from, Instant to, List<String> actions,
                                                        List<JobState> states, List<String> externalIds, List<String> fileNames) {
        return eventRepository.findTimetableJobEvents(providerIds, from, to, actions, states, externalIds, fileNames);
    }

    public List<JobEvent> findExports(String exportType,List<Long> providerIds, int maxExportResults) {
        return eventRepository.getExports(exportType, providerIds,maxExportResults);
    }



    public void addEvent(Event event) {
        eventRepository.save(event);

        eventHandlers.forEach(handler -> handler.onEvent(event));
    }


    public void clearAll(String domain) {
        notificationRepository.clearAll(domain);
        eventRepository.clearAll(domain);
    }


    public void clear(String domain, Long providerId) {
        notificationRepository.clear(domain, providerId);
        eventRepository.clear(domain, providerId);
    }

    public void clearByDaysOrNumberEvents(int keepDays, int keepJobs) {
        Instant ageLimit = Instant.now().minus(keepDays, ChronoUnit.DAYS);
        String domain = JobEvent.JobDomain.TIMETABLE.name();

        Map<String, TimetableJob> jobsByCorrelationId = new HashMap<>();
        for (JobEventSummary summary : eventRepository.findJobEventSummaries(domain)) {
            jobsByCorrelationId.computeIfAbsent(summary.correlationId(), TimetableJob::new).add(summary);
        }

        List<String> correlationIdsToDelete = jobsByCorrelationId.values().stream()
                .collect(Collectors.groupingBy(TimetableJob::retentionKey))
                .values().stream()
                .flatMap(jobs -> jobs.stream()
                        .sorted(Comparator.comparing(TimetableJob::getLastEventTime).reversed())
                        .skip(keepJobs)
                        .filter(job -> job.getLastEventTime().isBefore(ageLimit)))
                .map(TimetableJob::getCorrelationId)
                .toList();

        logger.info("Found {} jobs to remove out of {}", correlationIdsToDelete.size(), jobsByCorrelationId.size());

        if (CollectionUtils.isEmpty(correlationIdsToDelete)) {
            return;
        }

        var partitions = Lists.partition(correlationIdsToDelete, MAX_DELETE_BATCH_SIZE);

        for (int i = 0; i < partitions.size(); i++) {
            logger.info("Removing jobs batch {} / {}", i + 1, partitions.size());
            notificationRepository.clearByCorrelationIds(domain, partitions.get(i));
            eventRepository.deleteByCorrelationIds(domain, partitions.get(i));
        }

        logger.info("Removed {} jobs", correlationIdsToDelete.size());
    }

    record RetentionKey(Long providerId, String referential, String kind) {
    }

    static class TimetableJob {

        private static final Set<String> IMPORT_ACTIONS = Set.of(
                TimeTableAction.FILE_TRANSFER.name(), TimeTableAction.FILE_CLASSIFICATION.name(), TimeTableAction.FILE_ANALYZE.name(),
                TimeTableAction.IMPORT.name(), "IMPORT_UTTU", "IMPORT_NETEX", "IMPORT_FARES");

        private static final Set<String> TH_SM_ACTIONS = Set.of(TH_SM_GENERATION, TH_SM_INTEGRATION);

        private static final String IMPORT_KIND = "IMPORT";

        private static final String VALIDATION_KIND = "VALIDATION";

        private static final String NEPTUNE_TYPE = "neptune";

        private static final String NEPTUNE_EXPORT_KIND = TimeTableAction.EXPORT.name() + "-" + NEPTUNE_TYPE;

        private final String correlationId;
        private final Set<Long> providerIds = new TreeSet<>();
        private final Set<String> referentials = new TreeSet<>();
        private final Set<String> actions = new TreeSet<>();
        private Instant lastEventTime;
        private boolean neptuneExport;

        TimetableJob(String correlationId) {
            this.correlationId = correlationId;
        }

        void add(JobEventSummary summary) {
            if (summary.providerId() != null) {
                providerIds.add(summary.providerId());
            }
            if (StringUtils.isNotEmpty(summary.referential())) {
                referentials.add(summary.referential());
            }
            if (summary.action() != null) {
                actions.add(summary.action());
            }
            if (TimeTableAction.EXPORT.name().equals(summary.action()) && NEPTUNE_TYPE.equals(summary.type())) {
                neptuneExport = true;
            }
            if (summary.lastEventTime() != null && (lastEventTime == null || summary.lastEventTime().isAfter(lastEventTime))) {
                lastEventTime = summary.lastEventTime();
            }
        }

        String getCorrelationId() {
            return correlationId;
        }

        Instant getLastEventTime() {
            return lastEventTime == null ? Instant.EPOCH : lastEventTime;
        }

        RetentionKey retentionKey() {
            Long providerId = providerIds.isEmpty() ? null : providerIds.iterator().next();
            String referential = providerId != null || referentials.isEmpty() ? null : referentials.iterator().next();
            return new RetentionKey(providerId, referential, kind());
        }

        String kind() {
            if (actions.stream().anyMatch(IMPORT_ACTIONS::contains)) {
                return IMPORT_KIND;
            }
            if (neptuneExport) {
                return NEPTUNE_EXPORT_KIND;
            }
            return actions.stream()
                    .filter(action -> action.startsWith(TimeTableAction.EXPORT.name()) || TH_SM_ACTIONS.contains(action))
                    .findFirst()
                    .orElse(VALIDATION_KIND);
        }
    }
}
