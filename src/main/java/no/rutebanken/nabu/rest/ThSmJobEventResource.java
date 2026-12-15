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

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.tags.Tags;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.DefaultValue;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import no.rutebanken.nabu.event.ThSmJobEventService;
import no.rutebanken.nabu.rest.domain.JobStatus;
import no.rutebanken.nabu.rest.domain.ThSmLatestStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;

import static no.rutebanken.nabu.event.ThSmJobEventService.TH_SM_ACTIONS;
import static org.rutebanken.helper.organisation.AuthorizationConstants.ROLE_ROUTE_DATA_ADMIN;

@Component
@Produces("application/json")
@Path("th-sm")
@Tags(value = {
        @Tag(name = "ThSmJobEventResource", description = "Theoretical stop monitoring generation and integration job event resource")
})
public class ThSmJobEventResource {

    private final ThSmJobEventService thSmJobEventService;

    public ThSmJobEventResource(ThSmJobEventService thSmJobEventService) {
        this.thSmJobEventService = thSmJobEventService;
    }

    @GET
    @PreAuthorize("hasRole('" + ROLE_ROUTE_DATA_ADMIN + "')")
    public List<JobStatus> history(@QueryParam("referential") String referential, @QueryParam("action") String action,
                                   @QueryParam("from") String from, @QueryParam("limit") @DefaultValue("50") int limit) {
        if (action != null && !TH_SM_ACTIONS.contains(action)) {
            throw new BadRequestException("Unknown action: " + action);
        }
        if (limit < 1) {
            throw new BadRequestException("limit must be >= 1");
        }
        Instant instantFrom;
        try {
            instantFrom = from == null ? null : Instant.parse(from);
        } catch (DateTimeParseException e) {
            throw new BadRequestException("from must be an ISO-8601 instant");
        }
        return thSmJobEventService.history(referential, action, instantFrom, limit);
    }

    @GET
    @Path("/latest")
    @PreAuthorize("hasRole('" + ROLE_ROUTE_DATA_ADMIN + "')")
    public List<ThSmLatestStatus> latest() {
        return thSmJobEventService.latest();
    }

    @GET
    @Path("/jobs/{correlationId}")
    @PreAuthorize("hasRole('" + ROLE_ROUTE_DATA_ADMIN + "')")
    public JobStatus job(@PathParam("correlationId") String correlationId) {
        return thSmJobEventService.job(correlationId)
                .orElseThrow(() -> new NotFoundException("No job found for correlationId " + correlationId));
    }
}
