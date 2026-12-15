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

import lombok.extern.slf4j.Slf4j;
import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.provider.ProviderRepository;
import no.rutebanken.nabu.provider.model.Provider;
import no.rutebanken.nabu.repository.EventRepository;
import no.rutebanken.nabu.rest.domain.JobStatus;
import no.rutebanken.nabu.rest.domain.JobStatusEvent;
import no.rutebanken.nabu.rest.domain.ThSmLatestStatus;
import no.rutebanken.nabu.rest.mapper.JobStatusMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import static no.rutebanken.nabu.event.EventService.TH_SM_GENERATION;
import static no.rutebanken.nabu.event.EventService.TH_SM_INTEGRATION;

@Service
@Transactional(readOnly = true)
@Slf4j
public class ThSmJobEventService {

    public static final List<String> TH_SM_ACTIONS = List.of(TH_SM_GENERATION, TH_SM_INTEGRATION);

    private final EventRepository eventRepository;

    private final ProviderRepository providerRepository;

    public ThSmJobEventService(EventRepository eventRepository, ProviderRepository providerRepository) {
        this.eventRepository = eventRepository;
        this.providerRepository = providerRepository;
    }

    /**
     * TH SM jobs, newest first. A null action means both generation and integration.
     */
    public List<JobStatus> history(String referential, String action, Instant from, int limit) {
        List<String> actions = action == null ? TH_SM_ACTIONS : List.of(action);
        return convert(eventRepository.findTimetableJobEventsByReferential(referential, actions, from, limit)).reversed();
    }

    /**
     * Latest generation and integration job per referential, sorted by referential.
     */
    public List<ThSmLatestStatus> latest() {
        Map<String, ThSmLatestStatus> latestByReferential = new TreeMap<>();
        for (JobStatus job : convert(eventRepository.findLatestTimetableJobEventsPerReferential(TH_SM_ACTIONS))) {
            JobStatusEvent first = job.getEvents().getFirst();
            if (first.referential == null) {
                continue;
            }
            ThSmLatestStatus latest = latestByReferential.computeIfAbsent(first.referential, ThSmLatestStatus::new);
            if (TH_SM_GENERATION.equals(first.action)) {
                latest.setGeneration(job);
            } else if (TH_SM_INTEGRATION.equals(first.action)) {
                latest.setIntegration(job);
            }
        }
        return new ArrayList<>(latestByReferential.values());
    }

    public Optional<JobStatus> job(String correlationId) {
        return convert(eventRepository.findJobEventsByCorrelationId(correlationId)).stream().findFirst();
    }

    /**
     * TH SM integration events are sent by referential only: set the provider id from the referential when it is missing.
     */
    public void resolveProviderId(JobEvent event) {
        if (event.getProviderId() != null || StringUtils.isBlank(event.getReferential())
                || !TH_SM_INTEGRATION.equals(event.getAction())) {
            return;
        }
        String referential = event.getReferential();
        try {
            providerRepository.getProviders().stream()
                    .filter(provider -> provider.chouetteInfo != null && referential.equalsIgnoreCase(provider.chouetteInfo.referential))
                    .map(Provider::getId)
                    .findFirst()
                    .ifPresent(event::setProviderId);
        } catch (RuntimeException e) {
            log.warn("Unable to resolve providerId for referential {}: {}", referential, e.getMessage());
        }
    }

    private static List<JobStatus> convert(List<JobEvent> events) {
        return JobStatusMapper.convert(events, null, false);
    }
}
