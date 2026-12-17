package com.pvpreview;

import com.pvpreview.model.FightRecord;
import com.pvpreview.model.FightResult;
import com.pvpreview.model.PvPMode;
import com.pvpreview.storage.FightStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FightStorageTest {

    @Test
    void savesLoadsAndOrdersNewestFirst(@TempDir Path tempDir) {
        FightStorage storage = new FightStorage(tempDir, 50);

        FightRecord older = new FightRecord();
        older.id = "match_old";
        older.startedAtEpochMs = 1_000_000L;
        older.durationMs = 20_000L;
        older.opponentName = "Alpha";
        older.mode = PvPMode.NETHPOT;
        older.result = FightResult.LOSS;
        older.metrics.hitConfirmRatePct = 61.5;

        FightRecord newer = new FightRecord();
        newer.id = "match_new";
        newer.startedAtEpochMs = 2_000_000L;
        newer.durationMs = 35_000L;
        newer.opponentName = "Beta";
        newer.mode = PvPMode.SPEARMACE;
        newer.result = FightResult.WIN;
        newer.metrics.hitConfirmRatePct = 78.0;

        storage.save(older);
        storage.save(newer);

        // Reload fresh from disk
        FightStorage reloaded = new FightStorage(tempDir, 50);
        List<FightRecord> all = reloaded.getAllMatches();
        assertEquals(2, all.size());
        assertEquals("match_new", all.get(0).id);
        assertEquals("match_old", all.get(1).id);
        assertEquals(PvPMode.SPEARMACE, all.get(0).mode);
        assertEquals(78.0, all.get(0).metrics.hitConfirmRatePct);

        // Delete latest -> older becomes latest
        reloaded.delete("match_new");
        assertEquals(1, reloaded.getAllMatches().size());
        assertEquals("match_old", reloaded.getLatestMatch().id);
    }

    @Test
    void aggregatesOpponentSummariesAndCreatesSampleMatch(@TempDir Path tempDir) {
        FightStorage storage = new FightStorage(tempDir, 50);
        FightRecord sample = storage.createSampleMatch();
        assertNotNull(sample);
        assertEquals(PvPMode.SPEARMACE, sample.mode);
        assertFalse(sample.events.isEmpty());
        assertFalse(sample.exchanges.isEmpty());
        assertFalse(sample.hpSamples.isEmpty());
        assertFalse(sample.localCoachNotes.isEmpty());

        List<FightStorage.OpponentSummary> opps = storage.getOpponentSummaries();
        assertEquals(1, opps.size());
        assertEquals("SampleDuelist", opps.get(0).opponentName);
        assertEquals(1, opps.get(0).wins);
        assertEquals(PvPMode.SPEARMACE, opps.get(0).topMode);

        FightStorage.PlayerStats ps = storage.getPlayerStats();
        assertEquals(1, ps.totalMatches);
        assertEquals(1, ps.wins);
        assertEquals(100.0, ps.winRatePct);
        assertEquals(PvPMode.SPEARMACE, ps.favoriteMode);
    }
}
