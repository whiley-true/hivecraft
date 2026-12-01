package com.whileytrue.hivecraft.world;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;

/**
 * Whether the teams' APIs are there. Each team may have one, its address set on the team's screen at setup;
 * the game runs only while at least one of them is online and healthy (WorldStart freezes it otherwise).
 *
 * An API is asked for GET /api/health. It is healthy when it answers 200 with "status" and "database" both
 * "ok": an app that is up with its database down is not. One that misses two checks in a row is down, so a
 * single slow answer does not freeze the game; one not heard from yet is down.
 *
 * The Host Game screen asks the same question once, of one address, before there is a world: ask().
 */
public final class AppHealth {
    /** What one API said when it was asked once. */
    public enum Answer {
        /** It answered, and it and its database are well. */
        HEALTHY,
        /** It answered, but not that: an app with its database down, or something else at that address. */
        UNHEALTHY,
        /** Nothing answered in time. */
        SILENT,
        /** The address is not one an API can be asked at. */
        INVALID
    }

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Duration PATIENCE = Duration.ofSeconds(3);
    private static final int MISSES_ALLOWED = 1;
    private static HttpClient client;

    private final List<URI> apis = new ArrayList<>();
    /** Checks missed in a row, by API. One never heard from has no entry. */
    private final Map<URI, Integer> missed = new ConcurrentHashMap<>();

    /** @param addresses the teams' API addresses as the host typed them: http:// is assumed where no scheme is given */
    AppHealth(List<String> addresses) {
        for (String address : addresses) {
            try {
                URI api = healthOf(address);
                if (!this.apis.contains(api)) this.apis.add(api);
            } catch (IllegalArgumentException e) {
                LOGGER.warn("HiveCraft: \"{}\" is not an address an API can be asked at, so it is never healthy", address);
            }
        }
    }

    /** Where an API at this address is asked how it is. http:// is assumed where no scheme is given.
     *  @throws IllegalArgumentException when it is not an address */
    private static URI healthOf(String address) {
        String base = address.trim().replaceAll("/+$", "");
        if (!base.contains("://")) base = "http://" + base;
        URI api = URI.create(base + "/api/health");
        if (api.getHost() == null) throw new IllegalArgumentException("no host");
        return api;
    }

    private static HttpClient client() {
        if (client == null) client = HttpClient.newBuilder().connectTimeout(PATIENCE).build();
        return client;
    }

    /** Asks the API at an address once how it is. The answer comes in on a thread of its own. */
    public static CompletableFuture<Answer> ask(String address) {
        URI api;
        try {
            api = healthOf(address);
        } catch (IllegalArgumentException e) {
            return CompletableFuture.completedFuture(Answer.INVALID);
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(api).timeout(PATIENCE).GET().build();
            return client().sendAsync(request, HttpResponse.BodyHandlers.ofString())
                    .handle((response, problem) -> problem != null ? Answer.SILENT : healthy(response) ? Answer.HEALTHY : Answer.UNHEALTHY);
        } catch (IllegalArgumentException e) { // a scheme nothing can be asked over
            return CompletableFuture.completedFuture(Answer.INVALID);
        }
    }

    /** Asks every API how it is. The answers come in on their own; nothing waits for them. */
    void check() {
        for (URI api : this.apis) {
            HttpRequest request = HttpRequest.newBuilder(api).timeout(PATIENCE).GET().build();
            client().sendAsync(request, HttpResponse.BodyHandlers.ofString()).whenComplete((response, problem) -> {
                if (problem == null && healthy(response)) this.missed.put(api, 0);
                else this.missed.merge(api, MISSES_ALLOWED + 1, (before, first) -> before + 1); // never heard from: down at once
            });
        }
    }

    private static boolean healthy(HttpResponse<String> response) {
        if (response.statusCode() != 200) return false;
        try {
            JsonObject answer = JsonParser.parseString(response.body()).getAsJsonObject();
            return "ok".equals(answer.get("status").getAsString()) && "ok".equals(answer.get("database").getAsString());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Whether at least one team's API is online and healthy. */
    boolean anyUp() {
        for (URI api : this.apis) {
            Integer misses = this.missed.get(api);
            if (misses != null && misses <= MISSES_ALLOWED) return true;
        }
        return false;
    }
}
