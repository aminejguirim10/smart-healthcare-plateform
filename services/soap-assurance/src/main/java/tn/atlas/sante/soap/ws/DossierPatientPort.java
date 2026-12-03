package tn.atlas.sante.soap.ws;

import jakarta.jws.WebMethod;
import jakarta.jws.WebParam;
import jakarta.jws.WebResult;
import jakarta.jws.WebService;
import tn.atlas.sante.soap.model.ActeMedical;
import tn.atlas.sante.soap.model.ComparaisonGaranties;
import tn.atlas.sante.soap.model.DroitsCnam;
import tn.atlas.sante.soap.model.FeuilleDeSoins;
import tn.atlas.sante.soap.model.HistoriqueSoins;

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
