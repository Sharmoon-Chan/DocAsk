package com.kama.jchatmind.retrieval;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;

class RrfFusionTest {
    static Stream<Arguments> cases() throws Exception {
        try (var input = RrfFusionTest.class.getResourceAsStream("/retrieval-golden/hybrid/rrf.json")) {
            JsonNode cases = new ObjectMapper().readTree(input).get("cases");
            return StreamSupport.stream(cases.spliterator(), false).map(row -> Arguments.of(row.get("name").asText(), row));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void sharedFixturePreservesRanksDistancesAndInputs(String name, JsonNode fixture) {
        var vector = candidates(fixture.get("vector"));
        var keyword = candidates(fixture.get("keyword"));
        List<Double> before = Stream.concat(vector.stream(), keyword.stream()).map(row -> row.chunk().getDistance()).toList();
        var result = RrfFusion.fuse(vector, keyword, fixture.get("rrfK").asInt());
        assertEquals(strings(fixture.get("expectedIds")), result.stream().map(ScoredChunk::getId).toList());
        List<Double> distances = new ArrayList<>();
        fixture.get("expectedDistances").forEach(row -> distances.add(row.doubleValue()));
        assertEquals(distances, result.stream().map(ScoredChunk::getDistance).toList());
        assertEquals(before, Stream.concat(vector.stream(), keyword.stream()).map(row -> row.chunk().getDistance()).toList());
        for (ScoredChunk row : result) {
            vector.stream().filter(candidate -> candidate.chunk().getId().equals(row.getId()))
                    .forEach(candidate -> assertSame(candidate.chunk(), row));
        }
    }

    @Test
    void rejectsInvalidRanksAndDuplicateIdsWithoutExposingPayload() {
        assertTrue(RrfFusion.fuse(List.of(), List.of(), 60).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> RrfFusion.fuse(List.of(), List.of(), 0));
        ScoredChunk chunk = new ScoredChunk();
        chunk.setId("sensitive-id");
        chunk.setContent("sensitive-payload");
        assertEquals("invalid fusion candidate", assertThrows(IllegalArgumentException.class,
                () -> new RrfFusion.RankedCandidate(chunk, 0)).getMessage());
        var row = new RrfFusion.RankedCandidate(chunk, 1);
        assertEquals("duplicate fusion candidate", assertThrows(IllegalArgumentException.class,
                () -> RrfFusion.fuse(List.of(row, row), List.of(), 60)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> new RrfFusion.RankedCandidate(null, 1));
    }

    private static List<RrfFusion.RankedCandidate> candidates(JsonNode rows) {
        List<RrfFusion.RankedCandidate> result = new ArrayList<>();
        for (JsonNode row : rows) {
            ScoredChunk chunk = new ScoredChunk();
            chunk.setId(row.get("chunkId").asText());
            chunk.setDistance(row.get("distance").doubleValue());
            result.add(new RrfFusion.RankedCandidate(chunk, row.get("rank").asInt()));
        }
        return result;
    }

    private static List<String> strings(JsonNode rows) {
        List<String> result = new ArrayList<>();
        rows.forEach(row -> result.add(row.asText()));
        return result;
    }
}
