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

package no.rutebanken.nabu.rest.mapper;

import no.rutebanken.nabu.domain.event.ActionType;
import no.rutebanken.nabu.domain.event.JobEvent;
import no.rutebanken.nabu.rest.domain.JobStatus;
import no.rutebanken.nabu.rest.domain.JobStatusEvent;
import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static no.rutebanken.nabu.domain.event.TimeTableAction.IMPORT;

/**
 * Aggregates job events into one JobStatus per correlationId.
 */
public class JobStatusMapper {

    private static final String IMPORT_UTTU_ACTION = "IMPORT_UTTU";

    private static final Set<JobStatus.State> RUNNING_OR_OK_STATES = EnumSet.of(JobStatus.State.PENDING, JobStatus.State.STARTED,
            JobStatus.State.OK);

    private JobStatusMapper() {
        throw new IllegalStateException("Utility class");
    }

    public static List<JobStatus> convert(List<JobEvent> statusForProvider, ActionType actionType, boolean latest) {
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
    private static boolean isExludedType(String exludedTypes, String input){

        if (StringUtils.isEmpty(exludedTypes))
            return true;

        if (!exludedTypes.contains(","))
            return exludedTypes.equals(input);

        String[] exludedTypesTab = exludedTypes.split(",");
        return Arrays.asList(exludedTypesTab).contains(input);
    }

    public static List<JobStatus> convert(List<JobEvent> statusForProvider, ActionType actionType, boolean latest, List<String> actions, String excludeType) {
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

                if (currentAggregation.getTriggerOrigin() == null) {
                    currentAggregation.setTriggerOrigin(in.getTriggerOrigin());
                }
                if (in.getMetrics() != null) {
                    currentAggregation.setMetrics(in.getMetrics());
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

    private static JobStatus.State endStatusOf(List<JobStatusEvent> events) {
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
}
