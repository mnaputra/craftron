package io.github.mnaputra.craftron.stream;

import io.github.mnaputra.craftron.config.CraftronServerConfig;
import io.github.mnaputra.craftron.stream.HostElection.Candidate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HostElectionTest {
    private static final UUID ALICE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void electsLowestPingUnpausedCandidateAndFencesStaleEpochs() {
        HostElection election = new HostElection();
        Candidate alice = new Candidate(ALICE, "Alice", 80, false);
        Candidate bob = new Candidate(BOB, "Bob", 20, false);

        assertTrue(election.enableModeB(List.of(alice, bob), null, 1_000L));
        assertEquals(SyncMode.MODE_B_HOST_STREAM, election.mode());
        assertEquals(BOB, election.hostUuid());
        int epoch1 = election.hostEpoch();
        assertTrue(election.isValidEpoch(epoch1));
        assertFalse(election.isValidEpoch(epoch1 - 1));

        // Stale heartbeat or wrong sender is rejected
        assertFalse(election.recordHeartbeat(ALICE, epoch1, 2_000L));
        assertFalse(election.recordHeartbeat(BOB, epoch1 - 1, 2_000L));
        assertTrue(election.recordHeartbeat(BOB, epoch1, 2_000L));
    }

    @Test
    void stepsDownQualityBeforeFailoverAndFallsBackToModeAWhenEmpty() {
        HostElection defaultElection = new HostElection();
        Candidate alice = new Candidate(ALICE, "Alice", 30, false);
        Candidate bob = new Candidate(BOB, "Bob", 50, false);

        assertTrue(defaultElection.enableModeB(List.of(alice, bob), ALICE, 1_000L));
        assertEquals(StreamQuality.SD_480P30, defaultElection.snapshot().quality());

        HostElection election = new HostElection(StreamQuality.HD_720P30);
        assertTrue(election.enableModeB(List.of(alice, bob), ALICE, 1_000L));
        int epoch1 = election.hostEpoch();
        assertEquals(StreamQuality.HD_720P30, election.snapshot().quality());

        // Step down 720p30 -> 480p30 -> 480p15 -> failover to Bob
        assertTrue(election.stepDownOrFailover(ALICE, epoch1, List.of(alice, bob), 2_000L));
        assertEquals(StreamQuality.SD_480P30, election.snapshot().quality());
        assertTrue(election.stepDownOrFailover(ALICE, epoch1, List.of(alice, bob), 3_000L));
        assertEquals(StreamQuality.SD_480P15, election.snapshot().quality());
        assertTrue(election.stepDownOrFailover(ALICE, epoch1, List.of(alice, bob), 4_000L));
        assertEquals(BOB, election.hostUuid());
        assertEquals(epoch1 + 1, election.hostEpoch());
        assertEquals(StreamQuality.HD_720P30, election.snapshot().quality());

        // Bob times out with no other candidates -> falls back to Mode A
        assertFalse(election.checkTimeout(List.of(bob), 4_000L + HostElection.HOST_TIMEOUT_MS));
        assertTrue(election.checkTimeout(List.of(bob), 4_000L + HostElection.HOST_TIMEOUT_MS + 1));
        assertEquals(SyncMode.MODE_A_SHARED, election.mode());
        assertNull(election.hostUuid());
    }

    @Test
    void serverConfigDefaultsAndClampsModeBSettings(@TempDir Path tempDir) throws Exception {
        Path cfgFile = tempDir.resolve("craftron-server.json");
        CraftronServerConfig created = CraftronServerConfig.load(cfgFile);
        assertFalse(created.stream().allowModeBStreaming());
        assertEquals(25575, created.stream().streamRelayPort());
        assertEquals(1800, created.stream().maxStreamBitrateKbps());
        assertEquals(4, created.stream().maxHostedScreens());
        assertTrue(created.stream().allowModeBRemoteInput());
        assertEquals("480p30", created.stream().defaultStreamQuality());

        Files.writeString(cfgFile, """
                {
                  "allowModeBStreaming": true,
                  "streamRelayPort": 99999,
                  "streamPublicHost": "play.example.com",
                  "maxStreamBitrateKbps": 99999,
                  "maxHostedScreens": 100,
                  "allowModeBRemoteInput": false,
                  "defaultStreamQuality": "720p30"
                }
                """);
        CraftronServerConfig clamped = CraftronServerConfig.load(cfgFile);
        assertTrue(clamped.stream().allowModeBStreaming());
        assertEquals(65535, clamped.stream().streamRelayPort());
        assertEquals("play.example.com", clamped.stream().streamPublicHost());
        assertEquals(8000, clamped.stream().maxStreamBitrateKbps());
        assertEquals(32, clamped.stream().maxHostedScreens());
        assertFalse(clamped.stream().allowModeBRemoteInput());
        assertEquals("720p30", clamped.stream().defaultStreamQuality());

        assertEquals(StreamQuality.SD_480P30, StreamQuality.parse("unknown", StreamQuality.SD_480P30));
        assertEquals(StreamQuality.SD_480P15, StreamQuality.parse("480P15", StreamQuality.HD_720P30));
        assertEquals(StreamQuality.FHD_1080P30, StreamQuality.parse("1080p30", StreamQuality.SD_480P30));
        assertEquals(StreamQuality.FHD_1080P30, StreamQuality.parse("1080p20", StreamQuality.SD_480P30));
        assertEquals(StreamQuality.QHD_1440P30, StreamQuality.parse("1440p30", StreamQuality.SD_480P30));
        assertEquals(StreamQuality.QHD_1440P30, StreamQuality.parse("1440p15", StreamQuality.SD_480P30));
        assertEquals(StreamQuality.FHD_1080P30, StreamQuality.QHD_1440P30.stepDown());
        assertEquals(StreamQuality.HD_720P30, StreamQuality.FHD_1080P30.stepDown());
        assertEquals(StreamQuality.SD_480P30, StreamQuality.HD_720P30.stepDown());
        assertEquals(StreamQuality.SD_480P15, StreamQuality.SD_480P30.stepDown());
        assertNull(StreamQuality.SD_480P15.stepDown());
        assertEquals(StreamQuality.QHD_1440P30, StreamQuality.FHD_1080P30.next());
        assertEquals(StreamQuality.SD_480P15, StreamQuality.QHD_1440P30.next());
    }

    @Test
    void manualQualitySelectionPreservesHostEpoch() {
        HostElection election = new HostElection(StreamQuality.HD_720P30);
        Candidate alice = new Candidate(ALICE, "Alice", 30, false);
        assertTrue(election.enableModeB(List.of(alice), ALICE, 1_000L));
        int epoch = election.hostEpoch();

        assertTrue(election.setQuality(StreamQuality.QHD_1440P30, 2_000L));
        assertEquals(StreamQuality.QHD_1440P30, election.snapshot().quality());
        assertEquals(epoch, election.hostEpoch());
        assertFalse(election.setQuality(StreamQuality.QHD_1440P30, 3_000L));
    }
}
