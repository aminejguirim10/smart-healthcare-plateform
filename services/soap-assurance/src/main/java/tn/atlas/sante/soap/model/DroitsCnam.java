package tn.atlas.sante.soap.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "DroitsCnam", propOrder = {
        "ins", "immatriculation", "codeVignette", "regime", "ald", "tauxRemboursement",
        "plafondAnnuel", "droitsOuverts", "motif"
})
public class DroitsCnam {
    private String ins;
    private String immatriculation;
    private String codeVignette;
    private String regime;
    private boolean ald;
    private int tauxRemboursement;
    private double plafondAnnuel;
    private boolean droitsOuverts;
    private String motif;

    public DroitsCnam() {}

    public String getIns() { return ins; }
    public void setIns(String ins) { this.ins = ins; }
    public String getImmatriculation() { return immatriculation; }
    public void setImmatriculation(String immatriculation) { this.immatriculation = immatriculation; }
    public String getCodeVignette() { return codeVignette; }
    public void setCodeVignette(String codeVignette) { this.codeVignette = codeVignette; }
    public String getRegime() { return regime; }
    public void setRegime(String regime) { this.regime = regime; }
    public boolean isAld() { return ald; }
    public void setAld(boolean ald) { this.ald = ald; }
    public int getTauxRemboursement() { return tauxRemboursement; }
    public void setTauxRemboursement(int tauxRemboursement) { this.tauxRemboursement = tauxRemboursement; }
    public double getPlafondAnnuel() { return plafondAnnuel; }
    public void setPlafondAnnuel(double plafondAnnuel) { this.plafondAnnuel = plafondAnnuel; }
    public boolean isDroitsOuverts() { return droitsOuverts; }
    public void setDroitsOuverts(boolean droitsOuverts) { this.droitsOuverts = droitsOuverts; }
    public String getMotif() { return motif; }
    public void setMotif(String motif) { this.motif = motif; }
}
