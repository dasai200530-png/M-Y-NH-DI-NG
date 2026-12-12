package com.tetherlut.app.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class CloudDecisionTest {
    @Test fun `Ok thi di tiep`() {
        assertEquals(CloudDecision.Proceed, CloudDecision.of(GateResult.Ok, false))
    }

    @Test fun `chua co khoa hoac mat mang thi chan kem ly do`() {
        assertEquals(CloudDecision.Block(SuggestionRunner.GATE_NO_KEY), CloudDecision.of(GateResult.NoKey, true))
        assertEquals(CloudDecision.Block(SuggestionRunner.GATE_OFFLINE), CloudDecision.of(GateResult.Offline, false))
    }

    @Test fun `cham gioi han thi hoi, da xac nhan thi di tiep`() {
        val over = GateResult.OverLimit(100, 100)
        assertEquals(CloudDecision.Ask(100, 100), CloudDecision.of(over, false))
        assertEquals(CloudDecision.Proceed, CloudDecision.of(over, true))
    }
}
