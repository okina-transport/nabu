package no.rutebanken.nabu.jms.mapper;

import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.jms.dto.JobEventDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EventMapperTest {

    private final EventMapper eventMapper = new EventMapper();

    @Test
    void triggerOriginWithinColumnWidthIsKept() {
        assertThat(eventMapper.toJobEvent(dto("ISHTAR")).getTriggerOrigin()).isEqualTo("ISHTAR");
    }

    @Test
    void missingTriggerOriginStaysNull() {
        assertThat(eventMapper.toJobEvent(dto(null)).getTriggerOrigin()).isNull();
    }

    @Test
    void triggerOriginWiderThanColumnIsTruncated() {
        String tooWide = "X".repeat(JobEvent.TRIGGER_ORIGIN_MAX_LENGTH + 10);

        assertThat(eventMapper.toJobEvent(dto(tooWide)).getTriggerOrigin())
                .isEqualTo("X".repeat(JobEvent.TRIGGER_ORIGIN_MAX_LENGTH));
    }

    private static JobEventDTO dto(String triggerOrigin) {
        JobEventDTO dto = new JobEventDTO();
        dto.setTriggerOrigin(triggerOrigin);
        return dto;
    }
}
