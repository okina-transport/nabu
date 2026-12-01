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
import jakarta.ws.rs.*;
import no.rutebanken.nabu.domain.event.ActionType;
import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.domain.event.JobState;
import no.rutebanken.nabu.event.EventService;
import no.rutebanken.nabu.provider.ProviderRepository;
import no.rutebanken.nabu.provider.model.Provider;
import no.rutebanken.nabu.rest.domain.JobStatus;
import no.rutebanken.nabu.rest.domain.JobStatusEvent;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

import static no.rutebanken.nabu.domain.event.TimeTableAction.IMPORT;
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
public class TimeTableJobEventResource {

    private static final Logger logger = LoggerFactory.getLogger(TimeTableJobEventResource.class);

    private static final String STATUS_JOB_TYPE = JobEvent.JobDomain.TIMETABLE.name();

    private static final String IMPORT_UTTU_ACTION = "IMPORT_UTTU";

    private static final Set<JobStatus.State> RUNNING_OR_OK_STATES = EnumSet.of(JobStatus.State.PENDING, JobStatus.State.STARTED,
            JobStatus.State.OK);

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
            return convert(eventsForProvider, actionType, latest, actions, excludeType);
        } catch (Exception e) {
            logger.error("Erring fetching status for provider with id " + providerId + ": " + e.getMessage(), e);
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

            return convert(eventsForProvider, actionType, false, null, null);
        } catch (Exception e) {
            logger.error("Erring fetching status for provider with id " + providerId + ": " + e.getMessage(), e);
            throw e;
        }


    }

    private static void debugMessageFromInputProvider(Long providerId) {
        if (providerId == null) {
            logger.debug("Returning status for all providers");
        } else {
            logger.debug("Returning status for provider with id {}", providerId);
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

    public List<JobStatus> convert(List<JobEvent> statusForProvider, ActionType actionType, boolean latest) {
        return convert(statusForProvider, actionType, latest, null, null);
    }

    /**
     * Checks if the input string is an excluded type or not.
     * excludedTypes can be a single type (e.g : GTFS) or multiple types separated by comma (e.g:GTFS,NEPTUNE)
     * @param exludedTypes
     *      Type, or list of types separated by comma
     * @param input
     *      The input type to check
     * @return
     *      True : The input type is an exluded type
     *      False : The input type is NOT an excluded type
     */
    private boolean isExludedType(String exludedTypes, String input){

        if (StringUtils.isEmpty(exludedTypes))
            return true;

        if (!exludedTypes.contains(","))
            return exludedTypes.equals(input);

        String[] exludedTypesTab = exludedTypes.split(",");
        return Arrays.asList(exludedTypesTab).contains(input);
    }

    public List<JobStatus> convert(List<JobEvent> statusForProvider, ActionType actionType, boolean latest, List<String> actions, String excludeType) {
        List<JobStatus> list = new ArrayList<>();
        // Map from internal Status object to Rest service JobStatusEvent object
        String correlationId = null;
        JobStatus currentAggregation = null;

        List<JobEvent> sortedStatusForProvider = statusForProvider.stream().sorted(Comparator.comparing(JobEvent::getCorrelationId).thenComparing(JobEvent::getEventTime)).collect(Collectors.toList());

        for (JobEvent in : sortedStatusForProvider) {
            if (StringUtils.isBlank(excludeType) || StringUtils.isBlank(in.getType()) || (StringUtils.isNotBlank(in.getType()) && !isExludedType(excludeType,in.getType()))) {

                if (!in.getCorrelationId().equals(correlationId)) {

                    correlationId = in.getCorrelationId();

                    // Create new Aggregation
                    currentAggregation = new JobStatus();
                    currentAggregation.setFirstEvent(Date.from(in.getEventTime()));
                    currentAggregation.setFileName(in.getName());
                    currentAggregation.setCorrelationId(in.getCorrelationId());
                    currentAggregation.setProviderId(in.getProviderId());
                    currentAggregation.setUsername(in.getUsername());
                    currentAggregation.setDescription(in.getDescription());

                    list.add(currentAggregation);
                }

                if (ActionType.VALIDATOR.equals(actionType)) {
                    // validation job events might include export event: we don't want to include export events so that JobStatus.getActionType returns the correct action type
                    if (actions == null || actions.contains(in.getAction())) {
                        currentAggregation.addEvent(JobStatusEvent.createFromJobEvent(in));
                    }
                } else {
                    currentAggregation.addEvent(JobStatusEvent.createFromJobEvent(in));
                }
            }
        }

        for (JobStatus agg : list) {
            if(!agg.getEvents().isEmpty()) {
                JobStatusEvent event = agg.getEvents().getLast();
                agg.setLastEvent(event.date);
                List<JobStatusEvent> nonFaresEvents = agg.getEvents().stream().filter(e -> !isFaresImport(e)).toList();
                JobStatusEvent lastNonFaresEvent = nonFaresEvents.isEmpty() ? event : nonFaresEvents.getLast();
                agg.setEndStatus(endStatusOf(agg.getEvents()));
                long durationMillis = agg.getLastEvent().getTime() - agg.getFirstEvent().getTime();
                agg.setDurationMillis(durationMillis);
                agg.setFlexible(lastNonFaresEvent.getFlexible());

                List<JobStatusEvent> importEvents = nonFaresEvents
                        .stream().filter(e -> e.action.contains("IMPORT")).toList();
                if (!importEvents.isEmpty()){
                    agg.setType(importEvents.getLast().type);
                }else{
                    agg.setType(event.type);
                }
            }
        }

        list = list.stream().filter(agg -> !agg.getEvents().isEmpty()).collect(Collectors.toList());

        list.sort(Comparator.comparing(JobStatus::getFirstEvent));

        if (actionType != null && !list.isEmpty()) {
            if(latest) {
                return list.stream()
                        .filter(event -> event.getActionType().equals(actionType))
                        .reduce((first, second) -> second)
                        .map(Collections::singletonList)
                        .orElse(Collections.emptyList());
            }
            else {
                return list.stream()
                        .filter(event -> event.getActionType().equals(actionType))
                        .toList();
            }
        }

        if (latest && !list.isEmpty()) {
            return Collections.singletonList(list.getLast());
        }

        return list;
    }

    private static boolean isFaresImport(JobStatusEvent event) {
        return JobStatusEvent.IMPORT_FARES_ACTION.equals(event.action);
    }

    private static boolean isSubImport(JobStatusEvent event, boolean importedByChouette) {
        return isFaresImport(event) || (importedByChouette && IMPORT_UTTU_ACTION.equals(event.action));
    }

    static JobStatus.State endStatusOf(List<JobStatusEvent> events) {
        boolean importedByChouette = events.stream().anyMatch(e -> IMPORT.name().equals(e.action));
        List<JobStatusEvent> stepEvents = events.stream().filter(e -> !isSubImport(e, importedByChouette)).toList();
        JobStatus.State stepsStatus = (stepEvents.isEmpty() ? events : stepEvents).getLast().state;
        if (stepEvents.isEmpty() || stepsStatus != JobStatus.State.OK) {
            return stepsStatus;
        }

        Map<String, JobStatus.State> subImportsStatus = new LinkedHashMap<>();
        events.stream().filter(e -> isSubImport(e, importedByChouette)).forEach(e -> subImportsStatus.put(e.action, e.state));
        if (subImportsStatus.values().stream().anyMatch(state -> !RUNNING_OR_OK_STATES.contains(state))) {
            return JobStatus.State.FAILED;
        }
        if (subImportsStatus.values().stream().anyMatch(state -> state != JobStatus.State.OK)) {
            return JobStatus.State.STARTED;
        }
        return JobStatus.State.OK;
    }

    @DELETE
    @Path("/clear-events")
    public void clearEvents(@QueryParam("keepDays") final int keepDays, @QueryParam("keepJobs") final int keepJobs) {
        eventService.clearByDaysOrNumberEvents(keepDays, keepJobs);
    }

}
