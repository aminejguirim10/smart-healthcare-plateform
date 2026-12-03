package tn.atlas.sante.grpc.engine;

import tn.atlas.sante.grpc.gen.VitalSign;

import java.util.ArrayList;
import java.util.List;

public final class News2Scorer {

    private News2Scorer() {}

    public static Score calculate(VitalSign vitals) {
        List<Component> components = new ArrayList<>();
        add(components, "Fréquence respiratoire", vitals.getRespiratoryRate(),
                value -> value <= 8 ? 3 : value <= 11 ? 1 : value <= 20 ? 0 : value <= 24 ? 2 : 3);
        add(components, "Saturation en oxygène", vitals.getSpo2(),
                value -> value <= 91 ? 3 : value <= 93 ? 2 : value <= 95 ? 1 : 0);
        components.add(new Component("Oxygène supplémentaire", vitals.getSupplementalOxygen() ? 2 : 0));
        addTemperature(components, vitals.getTemperature());
        add(components, "Pression systolique", vitals.getSystolic(),
                value -> value <= 90 ? 3 : value <= 100 ? 2 : value <= 110 ? 1 : value <= 219 ? 0 : 3);
        add(components, "Fréquence cardiaque", vitals.getHeartRate(),
                value -> value <= 40 ? 3 : value <= 50 ? 1 : value <= 90 ? 0 : value <= 110 ? 1 : value <= 130 ? 2 : 3);
        components.add(new Component("Altération de l'état mental",
                vitals.getAlteredMentalStatus() ? 3 : 0));

        int total = components.stream().mapToInt(Component::points).sum();
        boolean complete = vitals.getRespiratoryRate() > 0
                && vitals.getSpo2() > 0
                && vitals.getTemperature() > 0
                && vitals.getSystolic() > 0
                && vitals.getHeartRate() > 0
                && vitals.hasSupplementalOxygen()
                && vitals.hasAlteredMentalStatus();
        List<String> details = components.stream()
                .map(component -> component.name() + ": " + component.points())
                .toList();
        return new Score(total, complete, components, details);
    }

    private static void add(List<Component> components, String name, int value, Scoring scoring) {
        if (value > 0) {
            components.add(new Component(name, scoring.points(value)));
        }
    }

    private static void addTemperature(List<Component> components, double value) {
        if (value <= 0) {
            return;
        }
        int points = value <= 35.0 ? 3
                : value <= 36.0 ? 1
                : value <= 38.0 ? 0
                : value <= 39.0 ? 1
                : 2;
        components.add(new Component("Température", points));
    }

    @FunctionalInterface
    private interface Scoring {
        int points(int value);
    }

    public record Component(String name, int points) {}

    public record Score(int total, boolean complete, List<Component> components, List<String> details) {
        public boolean requiresEscalation() {
            return complete && (total >= 5 || components.stream().anyMatch(component -> component.points() == 3));
        }

        public String severity() {
            return total >= 7 ? "CRITIQUE" : "ELEVE";
        }
    }
}
