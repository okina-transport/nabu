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

package no.rutebanken.nabu.jms.mapper;

import lombok.extern.slf4j.Slf4j;
import no.rutebanken.nabu.domain.event.CrudEvent;
import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.jms.dto.CrudEventDTO;
import no.rutebanken.nabu.jms.dto.JobEventDTO;
import org.apache.commons.lang3.StringUtils;
import org.wololo.jts2geojson.GeoJSONReader;

@Slf4j
public class EventMapper {

    public CrudEvent toCrudEvent(CrudEventDTO dto) {
        CrudEvent event = new CrudEvent();

        event.setAction(dto.getAction());
        event.setCorrelationId(dto.getCorrelationId());
        event.setEventTime(dto.getEventTime());
        event.setExternalId(dto.getExternalId());
        event.setName(dto.getName());
        event.setChangeType(dto.getChangeType());

        event.setEntityType(dto.getEntityType());
        event.setVersion(dto.getVersion());
        event.setEntityClassifier(dto.getEntityClassifier());
        event.setOldValue(dto.getOldValue());
        event.setNewValue(dto.getNewValue());
        event.setComment(dto.getComment());
        event.setUsername(dto.getUsername());
        event.setDescription(dto.getDescription());
        event.setType(dto.getType());
        event.setLocation(dto.getLocation());

        if (dto.getGeometry() != null) {
            event.setGeometry(new GeoJSONReader().read(dto.getGeometry()));
        }

        return event;
    }

    public JobEvent toJobEvent(JobEventDTO dto) {
        JobEvent event = new JobEvent();
        event.setAction(dto.getAction());
        event.setCorrelationId(dto.getCorrelationId());
        event.setEventTime(dto.getEventTime());
        event.setExternalId(dto.getExternalId());
        event.setName(dto.getName());
        event.setProviderId(dto.getProviderId());
        event.setReferential(dto.getReferential());
        event.setState(dto.getState());
        event.setDomain(dto.getDomain());
        event.setUsername(dto.getUsername());
        event.setDescription(dto.getDescription());
        event.setType(dto.getType());
        event.setLugStatus(dto.getLugStatus());
        event.setTriggerOrigin(triggerOrigin(dto));
        event.setMetrics(dto.getMetrics());
        event.setFlexible(dto.getFlexible());

        return event;
    }

    /**
     * Truncated to the column width: a wider value would make the insert fail and the event be lost.
     */
    private static String triggerOrigin(JobEventDTO dto) {
        String triggerOrigin = dto.getTriggerOrigin();
        if (StringUtils.length(triggerOrigin) > JobEvent.TRIGGER_ORIGIN_MAX_LENGTH) {
            log.warn("Trigger origin of job event {} longer than {} characters, truncated: {}",
                    dto.getCorrelationId(), JobEvent.TRIGGER_ORIGIN_MAX_LENGTH, triggerOrigin);
            return StringUtils.truncate(triggerOrigin, JobEvent.TRIGGER_ORIGIN_MAX_LENGTH);
        }
        return triggerOrigin;
    }
}
