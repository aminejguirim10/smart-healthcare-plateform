package tn.atlas.sante.soap.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlElement;
import jakarta.xml.bind.annotation.XmlType;
import java.util.ArrayList;
import java.util.List;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "HistoriqueSoins", propOrder = {"ins", "feuilles"})
public class HistoriqueSoins {
    private String ins;
    @XmlElement(name = "feuille")
    private List<FeuilleDeSoins> feuilles = new ArrayList<>();

    public HistoriqueSoins() {}

    public String getIns() { return ins; }
    public void setIns(String ins) { this.ins = ins; }
    public List<FeuilleDeSoins> getFeuilles() { return feuilles; }
    public void setFeuilles(List<FeuilleDeSoins> feuilles) { this.feuilles = feuilles; }
}
