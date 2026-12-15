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

package no.rutebanken.nabu.jms;

import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.event.EventService;
import no.rutebanken.nabu.event.ThSmJobEventService;
import no.rutebanken.nabu.jms.dto.JobEventDTO;
import no.rutebanken.nabu.jms.mapper.EventMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jms.annotation.JmsListener;
import org.springframework.stereotype.Component;

@Component
public class JobEventListener {

    private static final Logger LOGGER = LoggerFactory.getLogger(JobEventListener.class);

    private final EventService eventService;

    private final EventMapper eventMapper;

    private final ThSmJobEventService thSmJobEventService;

    public JobEventListener(EventService eventService, ThSmJobEventService thSmJobEventService) {
        this.eventService = eventService;
        this.thSmJobEventService = thSmJobEventService;
        eventMapper = new EventMapper();
    }

    @JmsListener(destination = "JobEventQueue")
    public void processMessage(String content) {
        JobEventDTO dto = JobEventDTO.fromString(content);

        JobEvent event = eventMapper.toJobEvent(dto);
        thSmJobEventService.resolveProviderId(event);
        LOGGER.info("Received job event: {}", event);
        eventService.addEvent(event);
    }

}
