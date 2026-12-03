package tn.atlas.sante.soap.model;

import jakarta.xml.bind.annotation.XmlAccessType;
import jakarta.xml.bind.annotation.XmlAccessorType;
import jakarta.xml.bind.annotation.XmlType;

@XmlAccessorType(XmlAccessType.FIELD)
@XmlType(name = "ComparaisonGaranties", propOrder = {
        "ins", "droitsActuels", "droitsAnterieurs", "ecartTaux", "recommandation"
})
public class ComparaisonGaranties {
    private String ins;
    private DroitsCnam droitsActuels;
    private DroitsCnam droitsAnterieurs;
    private int ecartTaux;
    private String recommandation;

    public ComparaisonGaranties() {}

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
