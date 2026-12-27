package de.perdian.flightlog.modules.flights.lookup.impl;

import de.perdian.flightlog.modules.aircrafts.model.Aircraft;
import de.perdian.flightlog.modules.aircrafts.model.AircraftType;
import de.perdian.flightlog.modules.aircrafts.persistence.AircraftTypesRepository;
import de.perdian.flightlog.modules.airlines.persistence.AirlinesRepository;
import de.perdian.flightlog.modules.airports.model.Airport;
import de.perdian.flightlog.modules.airports.model.AirportContact;
import de.perdian.flightlog.modules.airports.persistence.AirportsRepository;
import de.perdian.flightlog.modules.flights.lookup.FlightLookupRequest;
import de.perdian.flightlog.modules.flights.lookup.FlightLookupSource;
import de.perdian.flightlog.modules.flights.shared.model.Flight;
import de.perdian.flightlog.support.FlightlogHelper;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;

@Component
class Flightradar24LookupSource implements FlightLookupSource {

    private static final Logger log = LoggerFactory.getLogger(Flightradar24LookupSource.class);

    private AircraftTypesRepository aircraftTypesRepository = null;
    private AirportsRepository airportsRepository = null;
    private AirlinesRepository airlinesRepository = null;
    private OkHttpClient httpClient = new OkHttpClient.Builder().build();

    @Override
    public List<Flight> lookupFlights(FlightLookupRequest flightLookupRequest) {

        String httpUrl = "https://www.flightradar24.com/data/flights/" + flightLookupRequest.getAirlineCode() + flightLookupRequest.getFlightNumber();
        log.debug("Querying flightradar24 for flight {}{} on {} using URL: {}", flightLookupRequest.getAirlineCode(), flightLookupRequest.getFlightNumber(), flightLookupRequest.getDepartureDate(), httpUrl);
        Request httpRequest = new Request.Builder()
            .get().url(httpUrl)
            .addHeader("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0.0.0 Safari/537.36 OPR/124.0.0.0 (Edition developer)").build();
        try (Response httpResponse = this.getHttpClient().newCall(httpRequest).execute()) {
            String httpResponseBody = httpResponse.body().string();
            Document htmlDocument = Jsoup.parse(httpResponseBody);
            Element dataTableElement = htmlDocument.selectFirst("table[aria-labelledby='flight-history-title']");
            if (dataTableElement != null) {
                return this.createFlightFromDataTable(dataTableElement, flightLookupRequest.getAirlineCode(), flightLookupRequest.getFlightNumber(), flightLookupRequest);
            }
        } catch (Exception e) {
            log.debug("Cannot retreive data from flightradar24 for: {}", flightLookupRequest, e);
        }

        return Collections.emptyList();

    }

    private List<Flight> createFlightFromDataTable(Element dataTableElement, String airlineCode, String flightNumber, FlightLookupRequest flightLookupRequest) {
        return new Flightradar24DataTable(dataTableElement).extractFlights().stream()
            .map(flight -> this.createFlight(airlineCode, flightNumber, flight))
            .filter(flightLookupRequest::test)
            .toList();
    }

    private Flight createFlight(String airlineCode, String flightNumber, Flightradar24DataFlight internalFlight) {

        Airport departureAirport = this.getAirportsRepository().loadAirportByCode(internalFlight.getDepartureAirportCode());
        LocalDateTime departureLocalTime = internalFlight.getDepartureTime();
        ZonedDateTime departureZonedTime = departureLocalTime.atZone(departureAirport.getTimezoneId());
        AirportContact departureContact = new AirportContact();
        departureContact.setAirport(departureAirport);
        departureContact.setDateLocal(departureZonedTime.toLocalDate());
        departureContact.setTimeLocal(departureZonedTime.toLocalTime());
        departureContact.setDateTimeUtc(departureZonedTime.toInstant());

        Airport arrivalAirport = this.getAirportsRepository().loadAirportByCode(internalFlight.getArrivalAirportCode());
        LocalDateTime arrivalLocalTime = internalFlight.getArrivalTime();
        ZonedDateTime arrivalZonedTime = arrivalLocalTime.atZone(arrivalAirport.getTimezoneId());
        if (arrivalZonedTime.isBefore(departureZonedTime)) {
            arrivalZonedTime = arrivalZonedTime.plus(1, ChronoUnit.DAYS);
        }
        AirportContact arrivalContact = new AirportContact();
        arrivalContact.setAirport(arrivalAirport);
        arrivalContact.setDateLocal(arrivalZonedTime.toLocalDate());
        arrivalContact.setTimeLocal(arrivalZonedTime.toLocalTime());
        arrivalContact.setDateTimeUtc(arrivalZonedTime.toInstant());

        Aircraft aircraft = new Aircraft();
        aircraft.setRegistration(internalFlight.getAircraftRegistration());
        AircraftType aircraftType = this.getAircraftTypesRepository().loadAircraftTypeByCode(internalFlight.getAircraftTypeCode());
        if (aircraftType == null) {
            log.warn("Cannot find aircraft type for code: {}", internalFlight.getAircraftTypeCode());
        } else {
            aircraft.setType(aircraftType.getTitle());
        }

        Flight externalFlight = new Flight();
        externalFlight.setDepartureContact(departureContact);
        externalFlight.setArrivalContact(arrivalContact);
        externalFlight.setFlightDistance(FlightlogHelper.computeDistanceInKilometers(departureAirport.getLongitude(), departureAirport.getLatitude(), arrivalAirport.getLongitude(), arrivalAirport.getLatitude()));
        externalFlight.setFlightDuration(Duration.between(departureZonedTime, arrivalZonedTime));
        externalFlight.setAircraft(aircraft);
        externalFlight.setAirline(this.getAirlinesRepository().loadAirlineByCode(airlineCode));
        externalFlight.setFlightNumber(flightNumber);
        return externalFlight;

    }

    AircraftTypesRepository getAircraftTypesRepository() {
        return this.aircraftTypesRepository;
    }
    @Autowired
    void setAircraftTypesRepository(AircraftTypesRepository aircraftTypesRepository) {
        this.aircraftTypesRepository = aircraftTypesRepository;
    }

    AirportsRepository getAirportsRepository() {
        return this.airportsRepository;
    }
    @Autowired
    void setAirportsRepository(AirportsRepository airportsRepository) {
        this.airportsRepository = airportsRepository;
    }

    AirlinesRepository getAirlinesRepository() {
        return this.airlinesRepository;
    }
    @Autowired
    void setAirlinesRepository(AirlinesRepository airlinesRepository) {
        this.airlinesRepository = airlinesRepository;
    }

    OkHttpClient getHttpClient() {
        return this.httpClient;
    }
    void setHttpClient(OkHttpClient httpClient) {
        this.httpClient = httpClient;
    }

}
