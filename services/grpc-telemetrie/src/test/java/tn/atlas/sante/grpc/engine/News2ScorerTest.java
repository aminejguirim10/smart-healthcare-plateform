package tn.atlas.sante.grpc.engine;

import tn.atlas.sante.grpc.gen.VitalSign;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class News2ScorerTest {

    @Test
    void scoresNormalObservationsAtZero() {
        News2Scorer.Score score = News2Scorer.calculate(vitals().build());

        assertEquals(0, score.total());
        assertTrue(score.complete());
        assertFalse(score.requiresEscalation());
    }

    @Test
    void appliesThreePointsForAnExtremeSingleParameter() {
        News2Scorer.Score score = News2Scorer.calculate(vitals().setRespiratoryRate(8).build());

        assertEquals(3, score.total());
        assertTrue(score.requiresEscalation());
    }

    @Test
    void escalatesAnAggregateScoreOfFive() {
        News2Scorer.Score score = News2Scorer.calculate(vitals()
                .setRespiratoryRate(24)
                .setSpo2(93)
                .setHeartRate(111)
                .build());

        assertEquals(6, score.total());
        assertTrue(score.requiresEscalation());
        assertEquals("ELEVE", score.severity());
    }

    @Test
    void includesOxygenAndAlteredMentalStatusPoints() {
        News2Scorer.Score score = News2Scorer.calculate(vitals()
                .setSupplementalOxygen(true)
                .setAlteredMentalStatus(true)
                .build());

        assertEquals(5, score.total());
        assertTrue(score.requiresEscalation());
    }

    @Test
    void marksMissingMeasurementsIncompleteWithoutEscalatingOnPartialScore() {
        News2Scorer.Score score = News2Scorer.calculate(vitals().setSpo2(0).setHeartRate(0).build());

        assertFalse(score.complete());
        assertFalse(score.requiresEscalation());
    }

    private VitalSign.Builder vitals() {
        return VitalSign.newBuilder()
                .setIns("90000001")
                .setHeartRate(72)
                .setSpo2(98)
                .setSystolic(120)
                .setDiastolic(80)
                .setTemperature(36.8)
                .setRespiratoryRate(16)
                .setSupplementalOxygen(false)
                .setAlteredMentalStatus(false);
    }
}
