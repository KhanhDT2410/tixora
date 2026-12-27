package com.tixora.backend;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.sql.DataSource;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ActiveProfiles("test")
@Sql(statements = "TRUNCATE TABLE processed_messages, booking_outbox, tickets, reservations, events")
@SpringBootTest(properties = "tixora.database.lock-timeout-ms=150")
@AutoConfigureMockMvc
class EventApiPostgresTests {
    private static final String PUBLIC_EVENTS = "/api/v1/events";
    private static final String ADMIN_EVENTS = "/api/v1/admin/events";
    private static final String ISSUER = "http://localhost:8081/realms/tixora";
    private static final RSAKey SIGNING_KEY = signingKey();
    private static HttpServer jwks;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) throws IOException {
        jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] response = new JWKSet(SIGNING_KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        jwks.createContext("/jwks", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        jwks.start();
        registry.add("tixora.security.issuer-uri", () -> ISSUER);
        registry.add("tixora.security.jwk-set-uri", () -> "http://127.0.0.1:" + jwks.getAddress().getPort() + "/jwks");
    }

    @AfterAll
    static void stopJwks() {
        if (jwks != null) {
            jwks.stop(0);
        }
    }

    @Test
    void authenticatesSignedJwtAndKeepsAdminAndUserIndependent() throws Exception {
        mvc.perform(get(PUBLIC_EVENTS)).andExpect(status().isOk());
        mvc.perform(get(ADMIN_EVENTS + "/1")).andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(get(ADMIN_EVENTS + "/1").header(HttpHeaders.AUTHORIZATION, "Bearer invalid"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_ACCESS_TOKEN"));
        mvc.perform(get(ADMIN_EVENTS + "/1").header(HttpHeaders.AUTHORIZATION, token("USER")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/me/tickets").header(HttpHeaders.AUTHORIZATION, token("ADMIN")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/me/reservations").header(HttpHeaders.AUTHORIZATION, token("ADMIN")))
                .andExpect(status().isForbidden());

        Instant future = Instant.now().plusSeconds(300);
        String wrongIssuer = token("http://localhost:8081/realms/another", "tixora-api", future, SIGNING_KEY);
        String wrongAudience = token(ISSUER, "another-api", future, SIGNING_KEY);
        String expired = token(ISSUER, "tixora-api", Instant.now().minusSeconds(1), SIGNING_KEY);
        String wrongSignature = token(ISSUER, "tixora-api", future, signingKey());
        for (String invalid : List.of(wrongIssuer, wrongAudience, expired, wrongSignature)) {
            mvc.perform(get(ADMIN_EVENTS + "/1").header(HttpHeaders.AUTHORIZATION, invalid))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_ACCESS_TOKEN"));
        }
        mvc.perform(options(ADMIN_EVENTS).header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "POST")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,content-type"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));
    }

    @Test
    void createsUpdatesAndListsEventsWithExactMoneyAndLiteralSearch() throws Exception {
        String marker = UUID.randomUUID().toString();
        String name = "Jazz %_ " + marker;
        String id = createEvent(name, "9999999999999999999");
        createEvent(name + " encore", "700");
        createEvent("Jazz XY " + marker, "120");

        mvc.perform(get(PUBLIC_EVENTS).param("q", "  JAZZ %_ " + marker + "  ").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].id").value(id))
                .andExpect(jsonPath("$.items[0].ticketPriceVnd").value("9999999999999999999"))
                .andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(get(PUBLIC_EVENTS).param("q", "   "))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10));
        mvc.perform(get(PUBLIC_EVENTS + "/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.description").value("A live event."));
        mvc.perform(get(PUBLIC_EVENTS + "/9223372036854775807")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EVENT_NOT_FOUND"));

        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "0").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Updated", "350000", 7, futureStart())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Updated"))
                .andExpect(jsonPath("$.totalCapacity").value(7));
        mvc.perform(get(ADMIN_EVENTS + "/" + id).header(HttpHeaders.AUTHORIZATION, token("ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.ticketPriceVnd").value("350000"));
        mvc.perform(get(PUBLIC_EVENTS).param("size", "101")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void rejectsInvalidEventInputs() throws Exception {
        String valid = body("Valid", "350000", 10, futureStart());
        for (String invalid : List.of(
                body(" ", "350000", 10, futureStart()),
                body("Valid", "35.5", 10, futureStart()),
                body("Valid", "10000000000000000000", 10, futureStart()),
                body("Valid", "350000", 0, futureStart()),
                body("Valid", "350000", 10, Instant.parse("2020-01-01T00:00:00Z")),
                valid.replace("\"350000\"", "350000"),
                valid.replace("\"totalCapacity\":10", "\"totalCapacity\":10.5"),
                valid.replaceFirst("}$", ",\"ownerSub\":\"unexpected\"}")
        )) {
            mvc.perform(post(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    @Test
    void normalizesTextFieldsAndEnforcesLengthAndNumericBoundaries() throws Exception {
        String maxName = "n".repeat(200);
        String maxDescription = "d".repeat(2000);
        String maxLocation = "l".repeat(255);
        var created = mvc.perform(post(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", "  " + maxName + "  ",
                                "description", "  " + maxDescription + "  ",
                                "location", "  " + maxLocation + "  ",
                                "startsAt", futureStart().toString(),
                                "ticketPriceVnd", "1",
                                "totalCapacity", 2147483647))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value(maxName))
                .andExpect(jsonPath("$.description").value(maxDescription))
                .andExpect(jsonPath("$.location").value(maxLocation))
                .andExpect(jsonPath("$.ticketPriceVnd").value("1"))
                .andExpect(jsonPath("$.totalCapacity").value(2147483647))
                .andReturn();
        String id = json.readTree(created.getResponse().getContentAsString()).get("id").stringValue();

        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "0").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of(
                                "name", "  Trimmed Event  ",
                                "description", "  Trimmed desc  ",
                                "location", "  Hanoi  ",
                                "startsAt", futureStart().toString(),
                                "ticketPriceVnd", "9999999999999999999",
                                "totalCapacity", 1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Trimmed Event"))
                .andExpect(jsonPath("$.description").value("Trimmed desc"))
                .andExpect(jsonPath("$.location").value("Hanoi"));

        for (String invalid : List.of(
                json.writeValueAsString(Map.of("name", "n".repeat(201), "description", "ok", "location", "ok",
                        "startsAt", futureStart().toString(), "ticketPriceVnd", "100", "totalCapacity", 10)),
                json.writeValueAsString(Map.of("name", "ok", "description", "d".repeat(2001), "location", "ok",
                        "startsAt", futureStart().toString(), "ticketPriceVnd", "100", "totalCapacity", 10)),
                json.writeValueAsString(Map.of("name", "ok", "description", "ok", "location", "l".repeat(256),
                        "startsAt", futureStart().toString(), "ticketPriceVnd", "100", "totalCapacity", 10)),
                body("ZeroPrice", "0", 10, futureStart()),
                body("NegativePrice", "-100", 10, futureStart()),
                body("LeadingZeroPrice", "0100", 10, futureStart()),
                body("NegativeCap", "100", -1, futureStart()),
                body("OverflowCap", "100", 1, futureStart()).replace("\"totalCapacity\":1", "\"totalCapacity\":2147483648")
        )) {
            mvc.perform(post(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                            .contentType(MediaType.APPLICATION_JSON).content(invalid))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    @Test
    void enforcesStartTimeRulesOnCreateAndUpdate() throws Exception {
        Instant past = Instant.now().minusSeconds(600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        mvc.perform(post(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("PastCreate", "100", 10, past)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("startsAt"));

        String id = createEvent("StartTimeRules", "100");
        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "0").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("StartTimeRules", "100", 10, past)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("startsAt"));

        Instant laterFuture = futureStart().plusSeconds(86400);
        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "0").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("StartTimeRules", "100", 10, laterFuture)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value(laterFuture.toString()));

        Instant startedAt = Instant.now().minusSeconds(600).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        jdbc.update("UPDATE events SET starts_at = ? WHERE id = ?", Timestamp.from(startedAt), Long.parseLong(id));

        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "1").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("StartedRenamed", "150", 10, startedAt)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("StartedRenamed"))
                .andExpect(jsonPath("$.startsAt").value(startedAt.toString()));

        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "2").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("StartedMoveFuture", "150", 10, futureStart())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("startsAt"));

        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "2").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("StartedMovePast", "150", 10, startedAt.minusSeconds(60))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("startsAt"));
    }

    @Test
    void preservesReservationAndTicketPriceSnapshotAfterEventPriceUpdate() throws Exception {
        String eventId = createEvent("PriceSnapshot", "350000");
        String user = token("USER", "snapshot-user");
        var created = mvc.perform(post("/api/v1/reservations").header(HttpHeaders.AUTHORIZATION, user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":\"" + eventId + "\",\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.unitPriceVnd").value("350000"))
                .andExpect(jsonPath("$.totalPriceVnd").value("700000"))
                .andReturn();
        String reservationId = json.readTree(created.getResponse().getContentAsString()).get("id").stringValue();

        mvc.perform(put(ADMIN_EVENTS + "/" + eventId).param("version", "0").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("PriceSnapshot", "500000", 10, futureStart())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketPriceVnd").value("500000"));

        mvc.perform(post("/api/v1/reservations/" + reservationId + "/confirm-payment")
                        .header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unitPriceVnd").value("350000"))
                .andExpect(jsonPath("$.totalPriceVnd").value("700000"));

        mvc.perform(get("/api/v1/me/tickets").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].unitPriceVnd").value("350000"));
    }

    @Test
    void calculatesInventoryAndRejectsCapacityConflictsAndLockContention() throws Exception {
        String id = createEvent("Inventory", "100");
        long eventId = Long.parseLong(id);
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        hold(eventId, 2, now.minusSeconds(50), true);
        hold(eventId, 3, now.minusSeconds(60), false);
        hold(eventId, 4, now.minusSeconds(300), false);
        mvc.perform(get(ADMIN_EVENTS + "/" + id + "/inventory").header(HttpHeaders.AUTHORIZATION, token("ADMIN")))
                .andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.soldQuantity").value(2)).andExpect(jsonPath("$.heldQuantity").value(3))
                .andExpect(jsonPath("$.remainingQuantity").value(5));
        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "0").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("Inventory", "100", 4, futureStart())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CAPACITY_BELOW_ALLOCATED"));
        mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "0").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("Inventory", "100", 5, futureStart())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.remainingQuantity").value(0));

        try (var locker = dataSource.getConnection()) {
            locker.setAutoCommit(false);
            try (var statement = locker.prepareStatement("SELECT id FROM events WHERE id = ? FOR UPDATE")) {
                statement.setLong(1, eventId);
                try (var locked = statement.executeQuery()) {
                    assertThat(locked.next()).isTrue();
                }
                mvc.perform(put(ADMIN_EVENTS + "/" + id).param("version", "1").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                                .contentType(MediaType.APPLICATION_JSON).content(body("Contention", "100", 10, futureStart())))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.code").value("BOOKING_CONTENTION"))
                        .andExpect(jsonPath("$.retryable").value(true));
            } finally {
                locker.rollback();
            }
        }
    }

    @Test
    void derivesPublicAvailabilityFromConfirmedAndActiveHeldInventory() throws Exception {
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);

        String temporaryId = createEvent("Temporary " + UUID.randomUUID(), "100");
        long temporaryEvent = Long.parseLong(temporaryId);
        hold(temporaryEvent, 2, now.minusSeconds(60), true);
        hold(temporaryEvent, 4, now.minusSeconds(60), false);
        hold(temporaryEvent, 4, now.minusSeconds(30), false);
        mvc.perform(get(PUBLIC_EVENTS + "/" + temporaryId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingQuantity").value(0))
                .andExpect(jsonPath("$.availabilityStatus").value("TEMPORARILY_UNAVAILABLE"));

        String soldId = createEvent("Sold " + UUID.randomUUID(), "100");
        long soldEvent = Long.parseLong(soldId);
        hold(soldEvent, 4, now.minusSeconds(60), true);
        hold(soldEvent, 4, now.minusSeconds(45), true);
        hold(soldEvent, 2, now.minusSeconds(30), true);
        mvc.perform(get(PUBLIC_EVENTS + "/" + soldId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingQuantity").value(0))
                .andExpect(jsonPath("$.availabilityStatus").value("SOLD_OUT"));

        String releasedId = createEvent("Released " + UUID.randomUUID(), "100");
        long releasedEvent = Long.parseLong(releasedId);
        hold(releasedEvent, 2, now.minusSeconds(60), true);
        hold(releasedEvent, 4, now.minusSeconds(600), false);
        hold(releasedEvent, 4, now.minusSeconds(500), false);
        mvc.perform(get(PUBLIC_EVENTS + "/" + releasedId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingQuantity").value(8))
                .andExpect(jsonPath("$.availabilityStatus").value("AVAILABLE"));
        mvc.perform(get(PUBLIC_EVENTS).param("q", "Released"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].availabilityStatus").value("AVAILABLE"));
    }

    @Test
    void bookingLifecycleAndOwnership() throws Exception {
        String eventId = createEvent("Booking", "350000");
        String user = token("USER");
        String other = token("USER", "another-subject");
        String body = "{\"eventId\":\"" + eventId + "\",\"quantity\":2}";
        var created = mvc.perform(post("/api/v1/reservations").header(HttpHeaders.AUTHORIZATION, user)
                .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.totalPriceVnd").value("700000")).andReturn();
        String id = json.readTree(created.getResponse().getContentAsString()).get("id").stringValue();
        mvc.perform(get("/api/v1/reservations/" + id).header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"));
        mvc.perform(post("/api/v1/reservations/" + id + "/confirm-payment").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RESERVATION_NOT_FOUND"));
        mvc.perform(get("/api/v1/me/reservations").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(id))
                .andExpect(jsonPath("$.items[0].eventName").value("Booking"))
                .andExpect(jsonPath("$.items[0].status").value("PENDING"))
                .andExpect(jsonPath("$.items[0].serverTime").exists())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/api/v1/me/reservations").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(post("/api/v1/reservations/" + id + "/confirm-payment").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticketIds.length()").value(2));
        mvc.perform(post("/api/v1/reservations/" + id + "/confirm-payment").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticketIds.length()").value(2));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tickets WHERE reservation_id = ?", Integer.class, UUID.fromString(id))).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_outbox WHERE reservation_id = ?", Integer.class, UUID.fromString(id))).isEqualTo(1);
        mvc.perform(get("/api/v1/me/tickets").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(10))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/api/v1/me/tickets?page=0&size=1").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.hasNext").value(true));
        mvc.perform(get("/api/v1/me/tickets?page=1&size=1").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.hasNext").value(false));
        mvc.perform(get("/api/v1/me/tickets").header(HttpHeaders.AUTHORIZATION, other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get("/api/v1/me/reservations").header(HttpHeaders.AUTHORIZATION, user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].status").value("CONFIRMED"));
    }

    @Test
    void myReservationsReportsAnOverduePendingHoldAsExpiredWithoutMutation() throws Exception {
        String eventId = createEvent("Expired reservation list", "100");
        var created = mvc.perform(post("/api/v1/reservations").header(HttpHeaders.AUTHORIZATION, token("USER"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"eventId\":\"" + eventId + "\",\"quantity\":1}"))
                .andExpect(status().isCreated()).andReturn();
        UUID reservationId = UUID.fromString(
                json.readTree(created.getResponse().getContentAsString()).get("id").stringValue());
        jdbc.update("""
                UPDATE reservations
                SET created_at = now() - interval '301 seconds', expires_at = now() - interval '1 second'
                WHERE id = ?
                """, reservationId);

        mvc.perform(get("/api/v1/me/reservations").header(HttpHeaders.AUTHORIZATION, token("USER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("EXPIRED"));
        assertThat(jdbc.queryForObject("SELECT status FROM reservations WHERE id = ?", String.class, reservationId))
                .isEqualTo("PENDING");
    }

    @Test
    void fiftyConcurrentAuthenticatedUsersCannotOversell() throws Exception {
        String eventId = createEvent("Fifty concurrent bookings", "100");
        int requestCount = 50;
        var ready = new CountDownLatch(requestCount);
        var start = new CountDownLatch(1);
        var statuses = new java.util.concurrent.ConcurrentLinkedQueue<Integer>();
        try (var workers = Executors.newFixedThreadPool(requestCount)) {
            List<Future<?>> requests = new java.util.ArrayList<>();
            for (int index = 0; index < requestCount; index++) {
                String authorization = token("USER", "concurrent-user-" + index);
                requests.add(workers.submit(() -> {
                    ready.countDown();
                    start.await();
                    int status = mvc.perform(post("/api/v1/reservations")
                                    .header(HttpHeaders.AUTHORIZATION, authorization)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"eventId\":\"" + eventId + "\",\"quantity\":1}"))
                            .andReturn().getResponse().getStatus();
                    statuses.add(status);
                    return null;
                }));
            }
            ready.await();
            start.countDown();
            for (Future<?> request : requests) request.get();
        }

        long successes = statuses.stream().filter(status -> status == 201).count();
        long businessConflicts = statuses.stream().filter(status -> status == 409).count();
        long retryableContention = statuses.stream().filter(status -> status == 503).count();
        long unexpected = statuses.stream().filter(status -> status != 201 && status != 409 && status != 503).count();
        long allocated = jdbc.queryForObject("""
                SELECT COALESCE(SUM(quantity), 0) FROM reservations
                WHERE event_id = ? AND (status = 'CONFIRMED' OR (status = 'PENDING' AND expires_at > now()))
                """, Long.class, Long.valueOf(eventId));
        long remaining = 10 - allocated;

        System.out.printf("50-request PostgreSQL run: total=%d, success=%d, businessConflict=%d, retryableContention=%d, unexpected=%d, allocated=%d, remaining=%d, oversold=%s%n",
                statuses.size(), successes, businessConflicts, retryableContention, unexpected, allocated,
                remaining, allocated > 10);
        assertThat(statuses).hasSize(requestCount);
        assertThat(unexpected).isZero();
        assertThat(allocated).isLessThanOrEqualTo(10);
        assertThat(allocated).isEqualTo(successes);
        assertThat(remaining).isGreaterThanOrEqualTo(0);
    }

    @Test
    void listsAdminEventsAuthoritativelyWithInventoryAndAuth() throws Exception {
        mvc.perform(get(ADMIN_EVENTS)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(get(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("USER")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        String marker = UUID.randomUUID().toString();
        String firstId = createEvent("Admin %_ " + marker, "250000");
        String secondId = createEvent("Admin %_ " + marker + " 2", "300000");
        createEvent("Admin XY " + marker, "100000");
        long firstEventId = Long.parseLong(firstId);
        Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        hold(firstEventId, 2, now.minusSeconds(60), true);
        hold(firstEventId, 3, now.minusSeconds(40), false);
        hold(firstEventId, 4, now.minusSeconds(305), false);

        mvc.perform(get(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .param("q", "  ADMIN %_ " + marker + "  ").param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(firstId))
                .andExpect(jsonPath("$.items[0].totalCapacity").value(10))
                .andExpect(jsonPath("$.items[0].soldQuantity").value(2))
                .andExpect(jsonPath("$.items[0].heldQuantity").value(3))
                .andExpect(jsonPath("$.items[0].remainingQuantity").value(5))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(1))
                .andExpect(jsonPath("$.hasNext").value(true));

        mvc.perform(put(ADMIN_EVENTS + "/" + firstId).param("version", "0").header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("Admin %_ " + marker + " Updated", "400000", 12, futureStart())))
                .andExpect(status().isOk());

        mvc.perform(get(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .param("q", "Admin %_ " + marker).param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.items[0].name").value("Admin %_ " + marker + " Updated"))
                .andExpect(jsonPath("$.items[0].ticketPriceVnd").value("400000"))
                .andExpect(jsonPath("$.items[0].totalCapacity").value(12))
                .andExpect(jsonPath("$.items[0].remainingQuantity").value(7))
                .andExpect(jsonPath("$.items[1].id").value(secondId))
                .andExpect(jsonPath("$.hasNext").value(false));

        mvc.perform(get(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN")).param("size", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void publishesOpenApiAndSwaggerUi() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"))
                .andExpect(jsonPath("$.components.schemas.ApiError").exists())
                .andExpect(jsonPath("$.paths['/api/v1/events'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/me/reservations'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/events'].get").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/events'].post.responses['201']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/admin/events/{eventId}'].put.responses['503']").exists());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }

    @Test
    void staleEditCannotOverwriteNewPrice() throws Exception {
        String path = ADMIN_EVENTS + "/" + createEvent("Original", "100");
        String admin = token("ADMIN");
        mvc.perform(put(path).header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body("Missing", "100", 10, futureStart())))
                .andExpect(status().isBadRequest());
        mvc.perform(put(path).param("version", "0").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body("New", "200", 10, futureStart())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        mvc.perform(put(path).param("version", "0").header(HttpHeaders.AUTHORIZATION, admin)
                        .contentType(MediaType.APPLICATION_JSON).content(body("Old", "100", 10, futureStart())))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EVENT_VERSION_CONFLICT"));
        mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, admin))
                .andExpect(jsonPath("$.ticketPriceVnd").value("200"));
    }

    @Test
    void rejectsNulBeforeDatabaseAccess() throws Exception {
        for (String path : List.of(PUBLIC_EVENTS, ADMIN_EVENTS)) {
            mvc.perform(get(path).param("q", "a\0b").header(HttpHeaders.AUTHORIZATION, token("ADMIN")))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors[0].field").value("q"));
        }
        mvc.perform(post(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body("a\0b", "100", 1, futureStart())))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors[0].field").value("name"));
    }

    @Test
    void largeHistoryOffsetsReturnEmptyPages() throws Exception {
        for (String path : List.of("/api/v1/me/reservations", "/api/v1/me/tickets")) {
            mvc.perform(get(path).param("page", "2147483647").header(HttpHeaders.AUTHORIZATION, token("USER")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
                    .andExpect(jsonPath("$.hasNext").value(false));
        }
    }

    @Test
    void publicReadsIncludeServerTimeEvenOnCacheHits() throws Exception {
        String id = createEvent("Clock", "100");
        for (String path : List.of(PUBLIC_EVENTS, PUBLIC_EVENTS + "/" + id)) {
            for (int i = 0; i < 2; i++) {
                mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().exists("X-Server-Time"));
            }
        }
    }

    private String createEvent(String name, String price) throws Exception {
        var result = mvc.perform(post(ADMIN_EVENTS).header(HttpHeaders.AUTHORIZATION, token("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content(body(name, price, 10, futureStart())))
                .andExpect(status().isCreated()).andExpect(header().exists(HttpHeaders.LOCATION)).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("id").stringValue();
    }

    private String body(String name, String price, int capacity, Instant start) {
        return json.writeValueAsString(Map.of("name", name, "description", "A live event.", "location", "Saigon",
                "startsAt", start.toString(), "ticketPriceVnd", price, "totalCapacity", capacity));
    }

    private void hold(long eventId, int quantity, Instant created, boolean confirmed) {
        jdbc.update("""
                INSERT INTO reservations
                    (id, event_id, owner_sub, quantity, unit_price_vnd, status, created_at, expires_at, confirmed_at)
                VALUES (?, ?, ?, ?, 100, ?, ?, ?, ?)
                """, UUID.randomUUID(), eventId, "fixture-owner", quantity, confirmed ? "CONFIRMED" : "PENDING",
                Timestamp.from(created), Timestamp.from(created.plusSeconds(300)), confirmed ? Timestamp.from(created) : null);
    }

    private static Instant futureStart() {
        return Instant.now().truncatedTo(java.time.temporal.ChronoUnit.DAYS).plusSeconds(172800);
    }

    private static RSAKey signingKey() {
        try {
            return new RSAKeyGenerator(2048).keyID("test-key").generate();
        } catch (JOSEException exception) {
            throw new IllegalStateException("Could not create JWT test key", exception);
        }
    }

    private static String token(String role, String subject) throws JOSEException {
        var claims = new JWTClaimsSet.Builder().issuer(ISSUER).audience("tixora-api")
                .subject(subject).expirationTime(Date.from(Instant.now().plusSeconds(300)))
                .claim("realm_access", Map.of("roles", List.of(role))).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNING_KEY.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(SIGNING_KEY));
        return "Bearer " + jwt.serialize();
    }

    private static String token(String role) throws JOSEException {
        return token(ISSUER, "tixora-api", Instant.now().plusSeconds(300), SIGNING_KEY, role);
    }

    private static String token(String issuer, String audience, Instant expiry, RSAKey key, String... roles)
            throws JOSEException {
        var claims = new JWTClaimsSet.Builder().issuer(issuer).audience(audience)
                .subject("local-test-subject").expirationTime(Date.from(expiry))
                .claim("realm_access", Map.of("roles", List.of(roles))).build();
        SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return "Bearer " + jwt.serialize();
    }
}


