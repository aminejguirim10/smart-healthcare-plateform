package tn.atlas.sante.soap.ws;

import jakarta.jws.WebService;
import tn.atlas.sante.soap.model.ActeMedical;
import tn.atlas.sante.soap.model.ComparaisonGaranties;
import tn.atlas.sante.soap.model.DroitsCnam;
import tn.atlas.sante.soap.model.FeuilleDeSoins;
import tn.atlas.sante.soap.model.HistoriqueSoins;
import tn.atlas.sante.soap.store.AssuranceStore;
import tn.atlas.sante.soap.security.PatientAccessPolicy;
import org.springframework.stereotype.Service;

@Service
@WebService(
        serviceName = "DossierPatientService",
        portName = "DossierPatientPort",
        targetNamespace = "http://atlas.sante.ma/dossier-patient",
        endpointInterface = "tn.atlas.sante.soap.ws.DossierPatientPort")
public class DossierPatientEndpoint implements DossierPatientPort {

    private final AssuranceStore store;
    private final PatientAccessPolicy patientAccess;

    public DossierPatientEndpoint(AssuranceStore store, PatientAccessPolicy patientAccess) {
        this.store = store;
        this.patientAccess = patientAccess;
    }

    @Override
    public DroitsCnam verifierDroitsCNAM(String ins, String codeActe) {
        patientAccess.requireAccess(ins);
        return store.verifierDroits(ins, codeActe);
    }

    @Override
    public FeuilleDeSoins emettreFeuilleDeSoins(String ins, ActeMedical acte) {
        patientAccess.requireAccess(ins);
        return store.emettreFeuille(ins, acte);
    }

    @Override
    public void annulerFeuilleDeSoins(String ins, String numeroFeuille) {
        patientAccess.requireAccess(ins);
        store.annulerFeuille(ins, numeroFeuille);
    }

    @Override
    public HistoriqueSoins consulterHistorique(String ins) {
        patientAccess.requireAccess(ins);
        return store.historique(ins);
    }

    @Override
    public ComparaisonGaranties comparerGaranties(String ins) {
        patientAccess.requireAccess(ins);
        return store.comparer(ins);
    }
}
