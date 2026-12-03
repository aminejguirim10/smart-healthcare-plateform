package tn.atlas.sante.soap.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "ActeMedical", propOrder = {
        "codeActe", "libelle", "lettreCle", "coefficient", "montant", "dateActe", "praticien"
})
public class ActeMedical {
    private String codeActe;
    private String libelle;
    private String lettreCle;
    private double coefficient;
    private double montant;
    private String dateActe;
    private String praticien;

    public ActeMedical() {}

    public ActeMedical(String codeActe, String libelle, String lettreCle, double coefficient,
                       double montant, String dateActe, String praticien) {
        this.codeActe = codeActe;
        this.libelle = libelle;
        this.lettreCle = lettreCle;
        this.coefficient = coefficient;
        this.montant = montant;
        this.dateActe = dateActe;
        this.praticien = praticien;
    }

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
