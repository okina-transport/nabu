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
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import lombok.extern.slf4j.Slf4j;
import no.rutebanken.nabu.domain.event.ActionType;
import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.domain.event.JobState;
import no.rutebanken.nabu.event.EventService;
import no.rutebanken.nabu.provider.ProviderRepository;
import no.rutebanken.nabu.provider.model.Provider;
import no.rutebanken.nabu.rest.domain.JobStatus;
import no.rutebanken.nabu.rest.mapper.JobStatusMapper;
import org.apache.commons.lang3.StringUtils;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static no.rutebanken.nabu.helper.organisation.APIAuthorizationConstants.READ_ROUTE_DATA;
import static no.rutebanken.nabu.rest.mapper.EnumMapper.convertEnums;
import static org.rutebanken.helper.organisation.AuthorizationConstants.ROLE_ROUTE_DATA_ADMIN;
import static org.rutebanken.helper.organisation.AuthorizationConstants.ROLE_ROUTE_DATA_EDIT;

@Component
@Produces("application/json")
@Path("timetable")
@Tags(value = {
        @Tag(name = "TimeTableJobEventResource", description = "Timetable job event resource")
})
@Slf4j
public class TimeTableJobEventResource {

    private static final String STATUS_JOB_TYPE = JobEvent.JobDomain.TIMETABLE.name();

    private final EventService eventService;

    private final ProviderRepository providerRepository;

    public TimeTableJobEventResource(EventService eventService, ProviderRepository providerRepository) {
        this.eventService = eventService;
        this.providerRepository = providerRepository;
    }

    @GET
    @Path("/{providerId}")
    @PreAuthorize("hasRole('" + ROLE_ROUTE_DATA_ADMIN + "') or hasRole('" + READ_ROUTE_DATA + "') or @providerAuthenticationService.hasRoleForProvider(authentication,'" + ROLE_ROUTE_DATA_EDIT + "',#providerId)")
    public List<JobStatus> listStatus(@PathParam("providerId") Long providerId, @QueryParam("from") String from,
                                      @QueryParam("to") String to, @QueryParam("action") List<String> actions,
                                      @QueryParam("state") List<JobStatus.State> states, @QueryParam("chouetteJobId") List<Long> jobIds,
                                      @QueryParam("fileName") List<String> fileNames, @QueryParam("actionType") ActionType actionType,
                                      @QueryParam("latest") boolean latest,
                                      @QueryParam("excludeType") String excludeType) {

        debugMessageFromInputProvider(providerId);

        Instant instantFrom = from == null ? null : Instant.parse(from);
        Instant instantTo = to == null ? null : Instant.parse(to);

        List<String> externalIds = jobIds == null ? null : jobIds.stream().map(Object::toString).collect(Collectors.toList());
        List<Long> relatedProviderIds = mapToAllRelatedProviderIds(providerId);
        try {
            List<JobEvent> eventsForProvider = eventService.findTimetableJobEvents(relatedProviderIds, instantFrom, instantTo,
                    actions, convertEnums(states, JobState.class), externalIds, fileNames);
            return JobStatusMapper.convert(eventsForProvider, actionType, latest, actions, excludeType);
        } catch (Exception e) {
            log.error("Erring fetching status for provider with id " + providerId + ": " + e.getMessage(), e);
            throw e;
        }
    }


    @GET
    @Path("getExports/{providerId}")
    @PreAuthorize("hasRole('" + ROLE_ROUTE_DATA_ADMIN + "') or hasRole('" + READ_ROUTE_DATA + "') or @providerAuthenticationService.hasRoleForProvider(authentication,'" + ROLE_ROUTE_DATA_EDIT + "',#providerId)")
    public List<JobStatus> listExportStatus(@PathParam("providerId") Long providerId, @QueryParam("exportType") String exportType,
                                      @QueryParam("maxResults") Integer maxResults) {


        debugMessageFromInputProvider(providerId);

        if (maxResults == null){
            maxResults = 20;
        }

        List<Long> relatedProviderIds = mapToAllRelatedProviderIds(providerId);
        try {

            List<JobEvent> eventsForProvider = eventService.findExports(exportType,relatedProviderIds,maxResults);

            ActionType actionType = null;
            if ("gtfs".equals(exportType)){
                actionType = ActionType.EXPORTER;
            }

            return JobStatusMapper.convert(eventsForProvider, actionType, false, null, null);
        } catch (Exception e) {
            log.error("Erring fetching status for provider with id " + providerId + ": " + e.getMessage(), e);
            throw e;
        }


    }

    private static void debugMessageFromInputProvider(Long providerId) {
        if (providerId == null) {
            log.debug("Returning status for all providers");
        } else {
            log.debug("Returning status for provider with id {}", providerId);
        }
    }

    /**
     * Return all ids for providers related to a given provider, that is the provider it self + either the provider that it migrates to or the provider that migrates to it.
     */
    private List<Long> mapToAllRelatedProviderIds(Long providerId) {
        if (providerId == null) {
            return new ArrayList<>();
        }
        List<Long> relatedProviderIds = providerRepository.getProviders().stream().filter(provider -> providerId.equals(provider.chouetteInfo.migrateDataToProvider))
                                                .map(provider -> provider.id).collect(Collectors.toList());
        relatedProviderIds.add(providerId);
        Provider provider = providerRepository.getProvider(providerId);
        if (provider != null && provider.chouetteInfo.migrateDataToProvider != null) {
            relatedProviderIds.add(provider.chouetteInfo.migrateDataToProvider);
        }

        return relatedProviderIds;
    }

    @GET
    @PreAuthorize("hasRole('" + ROLE_ROUTE_DATA_ADMIN + "') or hasRole('" + READ_ROUTE_DATA + "')")
    public List<JobStatus> listStatus(@QueryParam("from") String from,
                                      @QueryParam("to") String to, @QueryParam("action") List<String> actions,
                                      @QueryParam("state") List<JobStatus.State> states, @QueryParam("chouetteJobId") List<Long> jobIds,
                                      @QueryParam("fileName") List<String> fileNames, @QueryParam("actionType") ActionType actionType,
                                      @QueryParam("latest") boolean latest) {
        return listStatus(null, from, to, actions, states, jobIds, fileNames, actionType, latest, null);
    }

    @DELETE
    @PreAuthorize("hasRole('" + ROLE_ROUTE_DATA_ADMIN + "')")
    public void clearAllStatus() {
        eventService.clearAll(STATUS_JOB_TYPE);
    }

    @DELETE
    @Path("/{providerId}")
    @PreAuthorize("hasRole('" + ROLE_ROUTE_DATA_ADMIN + "')")
    public void clearStatusForProvider(@PathParam("providerId") Long providerId) {
        mapToAllRelatedProviderIds(providerId).stream().forEach(clearProviderId -> eventService.clear(STATUS_JOB_TYPE, clearProviderId));
    }

    @DELETE
    @Path("/clear-events")
    public void clearEvents(@QueryParam("keepDays") final int keepDays, @QueryParam("keepJobs") final int keepJobs) {
        eventService.clearByDaysOrNumberEvents(keepDays, keepJobs);
    }

}
