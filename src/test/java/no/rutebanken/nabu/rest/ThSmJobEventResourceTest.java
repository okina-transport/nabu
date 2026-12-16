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


package no.rutebanken.nabu.rest;

import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;
import no.rutebanken.nabu.BaseIntegrationTest;
import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.domain.event.JobState;
import no.rutebanken.nabu.domain.event.TimeTableAction;
import no.rutebanken.nabu.repository.EventRepository;
import no.rutebanken.nabu.rest.domain.JobStatus;
import no.rutebanken.nabu.rest.domain.ThSmLatestStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static no.rutebanken.nabu.event.EventService.TH_SM_GENERATION;
import static no.rutebanken.nabu.event.EventService.TH_SM_INTEGRATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ThSmJobEventResourceTest extends BaseIntegrationTest {

    private static final String GENERATION_METRICS = "{\"rowCount\":159944,\"durationMs\":4200}";

    @Autowired
    private ThSmJobEventResource resource;

    @Autowired
    private EventRepository eventRepository;

    private final Instant t0 = Instant.now().minus(1, ChronoUnit.HOURS);

    @BeforeEach
    void setUp() {
        saveJob("gen-tec-1", "tec", TH_SM_GENERATION, "CRON", t0, JobState.FAILED, null);
        saveJob("gen-tec-2", "tec", TH_SM_GENERATION, "ISHTAR", t0.plusSeconds(60), JobState.OK, GENERATION_METRICS);
        saveJob("int-tec-1", "tec", TH_SM_INTEGRATION, "STARTUP", t0.plusSeconds(120), JobState.OK, "{\"rowsRead\":10,\"skippedRealtime\":2,\"messagesSent\":8}");
        saveJob("gen-ost-1", "ost", TH_SM_GENERATION, "TRANSFER", t0.plusSeconds(30), JobState.OK, GENERATION_METRICS);
        saveJob("import-tec-1", "tec", TimeTableAction.IMPORT.name(), null, t0.plusSeconds(10), JobState.OK, null);
    }

    @Test
    void historyReturnsThSmJobsNewestFirst() {
        List<JobStatus> history = resource.history(null, null, null, 50);

        assertThat(history).extracting(JobStatus::getCorrelationId)
                .containsExactly("int-tec-1", "gen-tec-2", "gen-ost-1", "gen-tec-1");
    }

    @Test
    void historyFiltersByReferentialActionFromAndLimit() {
        assertThat(resource.history("tec", TH_SM_GENERATION, null, 50)).extracting(JobStatus::getCorrelationId)
                .containsExactly("gen-tec-2", "gen-tec-1");
        assertThat(resource.history("tec", null, t0.plusSeconds(90).toString(), 50)).extracting(JobStatus::getCorrelationId)
                .containsExactly("int-tec-1");
        assertThat(resource.history(null, null, null, 1)).extracting(JobStatus::getCorrelationId)
                .containsExactly("int-tec-1");
        assertThatThrownBy(() -> resource.history(null, TimeTableAction.IMPORT.name(), null, 50))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void historyRejectsInvalidFromAndLimit() {
        assertThatThrownBy(() -> resource.history(null, null, "yesterday", 50))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> resource.history(null, null, null, 0))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void historyExposesTriggerOriginAndLastMetrics() {
        JobStatus job = resource.history("tec", TH_SM_GENERATION, null, 1).getFirst();

        assertThat(job.getTriggerOrigin()).isEqualTo("ISHTAR");
        assertThat(job.getMetrics()).isEqualTo(GENERATION_METRICS);
        assertThat(job.getEndStatus()).isEqualTo(JobStatus.State.OK);
        assertThat(job.getEvents()).hasSize(3);
    }

    @Test
    void latestReturnsLatestGenerationAndIntegrationPerReferential() {
        List<ThSmLatestStatus> latest = resource.latest();

        assertThat(latest).extracting(ThSmLatestStatus::getReferential).containsExactly("ost", "tec");
        ThSmLatestStatus ost = latest.getFirst();
        assertThat(ost.getGeneration().getCorrelationId()).isEqualTo("gen-ost-1");
        assertThat(ost.getIntegration()).isNull();
        ThSmLatestStatus tec = latest.get(1);
        assertThat(tec.getGeneration().getCorrelationId()).isEqualTo("gen-tec-2");
        assertThat(tec.getIntegration().getCorrelationId()).isEqualTo("int-tec-1");
        assertThat(tec.getIntegration().getTriggerOrigin()).isEqualTo("STARTUP");
    }

    @Test
    void jobReturnsJobByCorrelationId() {
        JobStatus job = resource.job("gen-tec-1");

        assertThat(job.getCorrelationId()).isEqualTo("gen-tec-1");
        assertThat(job.getEndStatus()).isEqualTo(JobStatus.State.FAILED);
        assertThat(job.getTriggerOrigin()).isEqualTo("CRON");
        assertThat(job.getMetrics()).isNull();
        assertThatThrownBy(() -> resource.job("unknown")).isInstanceOf(NotFoundException.class);
    }

    private void saveJob(String correlationId, String referential, String action, String origin, Instant start, JobState endState, String metrics) {
        saveEvent(correlationId, referential, action, origin, start, JobState.PENDING, null);
        saveEvent(correlationId, referential, action, origin, start.plusSeconds(1), JobState.STARTED, null);
        saveEvent(correlationId, referential, action, origin, start.plusSeconds(2), endState, metrics);
    }

    private void saveEvent(String correlationId, String referential, String action, String origin, Instant time, JobState state, String metrics) {
        eventRepository.save(JobEvent.builder().domain(JobEvent.JobDomain.TIMETABLE).referential(referential).state(state)
                .triggerOrigin(origin).metrics(metrics)
                .action(action).correlationId(correlationId).eventTime(time).build());
    }
}
