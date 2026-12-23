package tn.dawri.poste;

import org.junit.Test;

import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.GeohashUtils;
import tn.dawri.poste.core.QrUtils;
import tn.dawri.poste.data.local.entity.TicketEntity;
import tn.dawri.poste.domain.model.ServiceStatus;
import tn.dawri.poste.domain.model.TicketStatus;
import tn.dawri.poste.domain.model.UserRole;
import tn.dawri.poste.ui.customer.TicketViewModel;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class FoundationUnitTest {
    @Test
    public void staleServiceTurnsUnconfirmedAfter30Minutes() {
        long now = 2_000_000_000L;
        assertEquals(
                ServiceStatus.AVAILABLE,
                DateTimeUtils.computeEffectiveStatus(ServiceStatus.AVAILABLE, now - 29L * 60_000L, now)
        );
        assertEquals(
                ServiceStatus.UNCONFIRMED,
                DateTimeUtils.computeEffectiveStatus(ServiceStatus.AVAILABLE, now - 31L * 60_000L, now)
        );
        assertEquals(
                ServiceStatus.UNCONFIRMED,
                DateTimeUtils.computeEffectiveStatus(ServiceStatus.LIMITED, 0L, now)
        );
    }

    @Test
    public void rolesParseFromClaimsSafely() {
        assertEquals(UserRole.ADMIN, UserRole.fromClaim("admin"));
        assertEquals(UserRole.AGENT, UserRole.fromClaim("agent"));
        assertEquals(UserRole.CUSTOMER, UserRole.fromClaim("customer"));
        assertEquals(UserRole.CUSTOMER, UserRole.fromClaim(null));
        assertEquals(UserRole.CUSTOMER, UserRole.fromClaim("superadmin"));
    }

    @Test
    public void ticketActiveStatesMatchStateMachine() {
        assertTrue(TicketStatus.WAITING.isActive());
        assertTrue(TicketStatus.ARRIVAL_REQUIRED.isActive());
        assertTrue(TicketStatus.CHECKED_IN.isActive());
        assertTrue(TicketStatus.CALLED.isActive());
        assertTrue(TicketStatus.IN_SERVICE.isActive());
        assertTrue(TicketStatus.INTERRUPTED.isActive());
        assertFalse(TicketStatus.COMPLETED.isActive());
        assertFalse(TicketStatus.CANCELLED.isActive());
        assertFalse(TicketStatus.NO_SHOW.isActive());
        assertFalse(TicketStatus.FAILED.isActive());
    }

    @Test
    public void geohashAndDistanceHelpersWorkForTunis() {
        String hash = GeohashUtils.encode(36.8002, 10.1815, 7);
        assertEquals(7, hash.length());
        assertFalse(GeohashUtils.neighborPrefixes(36.8002, 10.1815, 4).isEmpty());

        double meters = GeohashUtils.haversineMeters(36.8002, 10.1815, 36.8665, 10.1647);
        assertTrue(meters > 7000 && meters < 8000);
        assertEquals(20, GeohashUtils.estimateTravelMinutes(-1, 20.0));
        assertEquals(23, GeohashUtils.estimateTravelMinutes(meters, 20.0));
    }

    @Test
    public void branchQrParserValidatesVersionedFormat() {
        QrUtils.ParsedBranchQr parsed = QrUtils.parseBranchQr("DAWRI:v2:demo-tunis-centre:abc123token");
        assertNotNull(parsed);
        assertEquals(2, parsed.version);
        assertEquals("demo-tunis-centre", parsed.branchId);
        assertEquals("abc123token", parsed.token);

        assertNull(QrUtils.parseBranchQr("INVALID_QR"));
        assertNull(QrUtils.parseBranchQr("DAWRI:v0:branch:tok"));
        assertNull(QrUtils.parseBranchQr("DAWRI:v1:branch:"));
    }

    @Test
    public void progressBarClampsBetweenZeroAndHundred() {
        assertEquals(100, TicketViewModel.computeProgressPercent(0, 0));
        assertEquals(50, TicketViewModel.computeProgressPercent(10, 5));
        assertEquals(100, TicketViewModel.computeProgressPercent(10, 0));
        // Closer same-window or returning INTERRUPTED ticket bumps peopleAheadNow above baseline -> clamped to 0
        assertEquals(0, TicketViewModel.computeProgressPercent(4, 6));
        assertEquals(100, TicketViewModel.computeProgressPercent(4, -2));
    }

    @Test
    public void dualModeTimerSelectsCorrectModeAndNeverNegative() {
        long now = 1_000_000L;
        TicketEntity waiting = new TicketEntity(
                "t1", "u1", "b1", "Branch", "s1", "Svc", "2026-12-19", "P-001",
                TicketStatus.WAITING, 3, 2, 5, 240, now, 100L, 0L, 0L, false, 0L, null, null, now
        );
        TicketViewModel.TimerSpec wSpec = TicketViewModel.computeTimerSpec(waiting, now);
        assertEquals(TicketViewModel.TimerMode.ESTIMATED_WAIT, wSpec.mode);
        assertEquals(240_000L, wSpec.remainingMs);

        TicketEntity recalled = new TicketEntity(
                "t2", "u1", "b1", "Branch", "s1", "Svc", "2026-12-19", "P-002",
                TicketStatus.CALLED, 1, 0, 5, 0, now, 100L, 0L, now + 90_000L, false, 0L, "C1", null, now
        );
        TicketViewModel.TimerSpec rSpec = TicketViewModel.computeTimerSpec(recalled, now);
        assertEquals(TicketViewModel.TimerMode.RECALL_DEADLINE, rSpec.mode);
        assertEquals("01:30", TicketViewModel.formatCountdownMmSs(rSpec.remainingMs));
        assertEquals("00:00", TicketViewModel.formatCountdownMmSs(-5_000L));

        // Alone in queue (peopleAhead == 0, estimatedWaitSeconds == 0) right after extending +10 min
        TicketEntity extendedAlone = new TicketEntity(
                "t3", "u1", "b1", "Branch", "s1", "Svc", "2026-12-22", "P-003",
                TicketStatus.WAITING, 1, 0, 0, 0, now, 100L, 0L, 0L, true, now + 600_000L, null, null, now
        );
        TicketViewModel.TimerSpec eSpec = TicketViewModel.computeTimerSpec(extendedAlone, now);
        assertEquals(TicketViewModel.TimerMode.EXTENSION_HOLD, eSpec.mode);
        assertEquals(600_000L, eSpec.remainingMs);
        assertEquals("10:00", TicketViewModel.formatCountdownMmSs(eSpec.remainingMs));
    }
}
