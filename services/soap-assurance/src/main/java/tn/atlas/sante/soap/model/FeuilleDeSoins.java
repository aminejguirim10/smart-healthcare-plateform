package tn.atlas.sante.soap.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "FeuilleDeSoins", propOrder = {
        "numeroFeuille", "ins", "codeVignette", "acte", "montantEngage", "montantRembourse",
        "ticketModerateur", "statut", "horodatage"
})
public class FeuilleDeSoins {
    private String numeroFeuille;
    private String ins;
    private String codeVignette;
    private ActeMedical acte;
    private double montantEngage;
    private double montantRembourse;
    private double ticketModerateur;
    private String statut;
    private String horodatage;

    public FeuilleDeSoins() {}

    public String getNumeroFeuille() { return numeroFeuille; }
    public void setNumeroFeuille(String numeroFeuille) { this.numeroFeuille = numeroFeuille; }
    public String getIns() { return ins; }
    public void setIns(String ins) { this.ins = ins; }
    public String getCodeVignette() { return codeVignette; }
    public void setCodeVignette(String codeVignette) { this.codeVignette = codeVignette; }
    public ActeMedical getActe() { return acte; }
    public void setActe(ActeMedical acte) { this.acte = acte; }
    public double getMontantEngage() { return montantEngage; }
    public void setMontantEngage(double montantEngage) { this.montantEngage = montantEngage; }
    public double getMontantRembourse() { return montantRembourse; }
    public void setMontantRembourse(double montantRembourse) { this.montantRembourse = montantRembourse; }
    public double getTicketModerateur() { return ticketModerateur; }
    public void setTicketModerateur(double ticketModerateur) { this.ticketModerateur = ticketModerateur; }
    public String getStatut() { return statut; }
    public void setStatut(String statut) { this.statut = statut; }
    public String getHorodatage() { return horodatage; }
    public void setHorodatage(String horodatage) { this.horodatage = horodatage; }
}
