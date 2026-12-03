package tn.atlas.sante.orch.workflow;

public record Etape(int ordre, String protocole, String action, String statut, Object detail) {}
