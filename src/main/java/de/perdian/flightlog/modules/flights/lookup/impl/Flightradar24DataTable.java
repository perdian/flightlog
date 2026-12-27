package de.perdian.flightlog.modules.flights.lookup.impl;

import org.apache.commons.lang3.StringUtils;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

class Flightradar24DataTable {

    private static final Logger log = LoggerFactory.getLogger(Flightradar24DataTable.class);
    private static final DateTimeFormatter DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("h:mm a");
    private static final Pattern STATUS_PATTERN = Pattern.compile("(.*?) (\\d+\\:\\d+ .*?)");

    private Map<Flightradar24DataTableColumn, Integer> columnsToIndexMap = null;
    private Elements rowElements = null;

    Flightradar24DataTable(Element tableElement) {
        Map<Flightradar24DataTableColumn, Integer> columnsToIndexMap = new EnumMap<>(Flightradar24DataTableColumn.class);
        Element headerElement = tableElement.select("thead").first();
        Elements headerColumnElements = headerElement.select("th");
        for (int columnIndex = 0; columnIndex < headerColumnElements.size(); columnIndex++) {
            Element headerColumnElement = headerColumnElements.get(columnIndex);
            String headerColumnName = headerColumnElement.text().strip();
            Flightradar24DataTableColumn headerColumn = Flightradar24DataTableColumn.forColumnName(headerColumnName);
            if (headerColumn != null) {
                columnsToIndexMap.put(headerColumn, columnIndex);
            }
        }
        this.setColumnsToIndexMap(columnsToIndexMap);
        this.setRowElements(tableElement.select("tbody tr"));
    }

    List<Flightradar24DataFlight> extractFlights() {
        return this.getRowElements().stream()
            .map(this::extractFlightForRow)
            .filter(Objects::nonNull)
            .toList();
    }

    private Flightradar24DataFlight extractFlightForRow(Element rowElement) {
        try {

            Elements columns = rowElement.select("td");
            Element dateElement = columns.get(this.getColumnsToIndexMap().get(Flightradar24DataTableColumn.DATE));
            Element isoDateElement = dateElement == null ? null : dateElement.selectFirst("time");
            String isoDateString = isoDateElement == null ? null : isoDateElement.attr("datetime");

            Element fromElement = columns.get(this.getColumnsToIndexMap().get(Flightradar24DataTableColumn.FROM));
            Element fromAirportCodeElement = fromElement.selectFirst("span.text-semantic-airport-text");
            String fromAirportCode = fromAirportCodeElement == null ? null : fromAirportCodeElement.text().strip().toUpperCase();

            Element toElement = columns.get(this.getColumnsToIndexMap().get(Flightradar24DataTableColumn.TO));
            Element toAirportCodeElement = toElement.selectFirst("span.text-semantic-airport-text");
            String toAirportCode = toAirportCodeElement == null ? null : toAirportCodeElement.text().strip().toUpperCase();

            Element aircraftElement = columns.get(this.getColumnsToIndexMap().get(Flightradar24DataTableColumn.AIRCRAFT));
            Element aircraftLinkElement = aircraftElement == null ? null : aircraftElement.selectFirst("a");
            String aircraftTypeCode = aircraftLinkElement == null ? null : aircraftLinkElement.text().strip().toUpperCase();
            if (StringUtils.isEmpty(aircraftTypeCode)) {
                Element aircraftTypeCodeElement = aircraftElement.selectFirst("span.text-semantic-text-primary");
                aircraftTypeCode = aircraftTypeCodeElement == null ? null : aircraftTypeCodeElement.text().strip().toUpperCase();
            }
            Element aircraftRegistrationElement = aircraftElement.selectFirst("span.text-semantic-aircraft-registration-text");
            String aircraftRegistration = aircraftRegistrationElement == null ? null : aircraftRegistrationElement.text().strip().toUpperCase();

            Element departureTimeElement = columns.get(this.getColumnsToIndexMap().get(Flightradar24DataTableColumn.ACTUAL_DEPARTURE_TIME));
            String departureTimeString = departureTimeElement == null ? null : departureTimeElement.text().strip();

            Element statusElement = columns.get(this.getColumnsToIndexMap().get(Flightradar24DataTableColumn.STATUS));
            String statusString = statusElement == null ? null : statusElement.text().strip();
            Matcher statusMatcher = StringUtils.isEmpty(statusString) ? null : STATUS_PATTERN.matcher(statusString);
            String arrivalTimeString = null;
            if (statusMatcher.matches()) {
                String statusValueString = statusMatcher.group(1).strip();
                if ("Landed".equalsIgnoreCase(statusValueString)) {
                    arrivalTimeString = statusMatcher.group(2);
                }
            }

            if (StringUtils.isNoneEmpty(isoDateString, departureTimeString, arrivalTimeString)) {
                Flightradar24DataFlight flight = new Flightradar24DataFlight();
                flight.setDepartureAirportCode(fromAirportCode);
                flight.setDepartureTime(LocalTime.parse(departureTimeString, TIME_FORMATTER).atDate(LocalDate.parse(isoDateString, DATE_FORMATTER)));
                flight.setArrivalAirportCode(toAirportCode);
                flight.setArrivalTime(LocalTime.parse(arrivalTimeString, TIME_FORMATTER).atDate(LocalDate.parse(isoDateString, DATE_FORMATTER)));
                flight.setAircraftRegistration(aircraftRegistration);
                flight.setAircraftTypeCode(aircraftTypeCode);
                return flight;
            } else {
                return null;
            }

        } catch (Exception e) {
            log.warn("Cannot parse flight from Flighradar24", e);
            return null;
        }
    }

    private Map<Flightradar24DataTableColumn, Integer> getColumnsToIndexMap() {
        return this.columnsToIndexMap;
    }
    private void setColumnsToIndexMap(Map<Flightradar24DataTableColumn, Integer> columnsToIndexMap) {
        this.columnsToIndexMap = columnsToIndexMap;
    }

    private Elements getRowElements() {
        return this.rowElements;
    }
    private void setRowElements(Elements rowElements) {
        this.rowElements = rowElements;
    }

}
