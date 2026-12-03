package tn.atlas.sante.gql.api;

import tn.atlas.sante.gql.model.Records.DossierMedical;
import tn.atlas.sante.gql.model.Records.FicheIntervention;
import tn.atlas.sante.gql.store.DossierStore;
import tn.atlas.sante.gql.security.PatientAccessPolicy;
import org.springframework.graphql.data.method.annotation.Argument;
import org.springframework.graphql.data.method.annotation.QueryMapping;
import org.springframework.stereotype.Controller;

import java.util.List;

@Controller
public class DossierQuery {

    private final DossierStore store;
    private final PatientAccessPolicy patientAccess;

    public DossierQuery(DossierStore store, PatientAccessPolicy patientAccess) {
        this.store = store;
        this.patientAccess = patientAccess;
    }

    @QueryMapping
    public DossierMedical patient(@Argument String ins) {
        patientAccess.requireAccess(ins);
        return store.patient(ins);
    }

    @QueryMapping
    public List<DossierMedical> patients(@Argument String service, @Argument String pathologie, @Argument String risque) {
        return store.patients(service, pathologie, risque).stream()
                .filter(dossier -> patientAccess.canAccess(
                        org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication(),
                        dossier.ins()))
                .toList();
    }

    @QueryMapping
    public FicheIntervention ficheIntervention(@Argument String ins) {
        patientAccess.requireAccess(ins);
        return store.fiche(ins);
    }
}
