package tn.atlas.sante.orch.soap;

import jakarta.jws.WebMethod;
import jakarta.jws.WebParam;
import jakarta.jws.WebResult;
import jakarta.jws.WebService;
import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;

import java.util.ArrayList;
import java.util.List;

public final class SoapModels {
    private SoapModels() {}

    @XmlAccessorType(XmlAccessType.FIELD)
    @XmlType(name = "ActeMedical", propOrder = {
            "codeActe", "libelle", "lettreCle", "coefficient", "montant", "dateActe", "praticien"
    })
    public static class ActeMedical {
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String codeActe;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String libelle;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String lettreCle;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private double coefficient;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private double montant;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String dateActe;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String praticien;

        public String getCodeActe() { return codeActe; }
        public void setCodeActe(String codeActe) { this.codeActe = codeActe; }
        public String getLibelle() { return libelle; }
        public void setLibelle(String libelle) { this.libelle = libelle; }
        public String getLettreCle() { return lettreCle; }
        public void setLettreCle(String lettreCle) { this.lettreCle = lettreCle; }
        public double getCoefficient() { return coefficient; }
        public void setCoefficient(double coefficient) { this.coefficient = coefficient; }
        public double getMontant() { return montant; }
        public void setMontant(double montant) { this.montant = montant; }
        public String getDateActe() { return dateActe; }
        public void setDateActe(String dateActe) { this.dateActe = dateActe; }
        public String getPraticien() { return praticien; }
        public void setPraticien(String praticien) { this.praticien = praticien; }
    }

    @XmlAccessorType(XmlAccessType.FIELD)
    @XmlType(name = "DroitsCnam")
    public static class DroitsCnam {
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String ins;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String immatriculation;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String codeVignette;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String regime;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private boolean ald;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private int tauxRemboursement;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private double plafondAnnuel;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private boolean droitsOuverts;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String motif;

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

    @XmlAccessorType(XmlAccessType.FIELD)
    @XmlType(name = "FeuilleDeSoins")
    public static class FeuilleDeSoins {
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String numeroFeuille;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String ins;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String codeVignette;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private ActeMedical acte;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private double montantEngage;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private double montantRembourse;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private double ticketModerateur;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String statut;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String horodatage;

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

    @XmlAccessorType(XmlAccessType.FIELD)
    @XmlType(name = "HistoriqueSoins")
    public static class HistoriqueSoins {
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String ins;
        @XmlElement(name = "feuille", namespace = "http://atlas.sante.ma/dossier-patient")
        private List<FeuilleDeSoins> feuilles = new ArrayList<>();

        public String getIns() { return ins; }
        public void setIns(String ins) { this.ins = ins; }
        public List<FeuilleDeSoins> getFeuilles() { return feuilles; }
        public void setFeuilles(List<FeuilleDeSoins> feuilles) { this.feuilles = feuilles; }
    }

    @XmlAccessorType(XmlAccessType.FIELD)
    @XmlType(name = "ComparaisonGaranties")
    public static class ComparaisonGaranties {
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String ins;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private DroitsCnam droitsActuels;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private DroitsCnam droitsAnterieurs;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private int ecartTaux;
        @XmlElement(namespace = "http://atlas.sante.ma/dossier-patient")
        private String recommandation;

        public String getIns() { return ins; }
        public void setIns(String ins) { this.ins = ins; }
        public DroitsCnam getDroitsActuels() { return droitsActuels; }
        public void setDroitsActuels(DroitsCnam droitsActuels) { this.droitsActuels = droitsActuels; }
        public DroitsCnam getDroitsAnterieurs() { return droitsAnterieurs; }
        public void setDroitsAnterieurs(DroitsCnam droitsAnterieurs) { this.droitsAnterieurs = droitsAnterieurs; }
        public int getEcartTaux() { return ecartTaux; }
        public void setEcartTaux(int ecartTaux) { this.ecartTaux = ecartTaux; }
        public String getRecommandation() { return recommandation; }
        public void setRecommandation(String recommandation) { this.recommandation = recommandation; }
    }

    @WebService(name = "DossierPatientPort", targetNamespace = "http://atlas.sante.ma/dossier-patient")
    public interface DossierPatientPort {
        @WebMethod(operationName = "verifierDroitsCNAM")
        @WebResult(name = "droits")
        DroitsCnam verifierDroitsCNAM(
            @WebParam(name = "ins") String ins,
            @WebParam(name = "codeActe") String codeActe);

        @WebMethod(operationName = "emettreFeuilleDeSoins")
        @WebResult(name = "feuille")
        FeuilleDeSoins emettreFeuilleDeSoins(
            @WebParam(name = "ins") String ins,
            @WebParam(name = "acte") ActeMedical acte);

        @WebMethod(operationName = "annulerFeuilleDeSoins")
        void annulerFeuilleDeSoins(
            @WebParam(name = "ins") String ins,
            @WebParam(name = "numeroFeuille") String numeroFeuille);

        @WebMethod(operationName = "consulterHistorique")
        @WebResult(name = "historique")
        HistoriqueSoins consulterHistorique(@WebParam(name = "ins") String ins);

        @WebMethod(operationName = "comparerGaranties")
        @WebResult(name = "comparaison")
        ComparaisonGaranties comparerGaranties(@WebParam(name = "ins") String ins);
    }
}
