package tn.atlas.sante.soap.config;

import jakarta.xml.ws.Endpoint;
import tn.atlas.sante.soap.ws.DossierPatientEndpoint;
import org.apache.cxf.Bus;
import org.apache.cxf.jaxws.EndpointImpl;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class CxfConfig {

    @Bean
    public Endpoint publishDossierPatientEndpoint(Bus bus, DossierPatientEndpoint impl) {
        EndpointImpl endpoint = new EndpointImpl(bus, impl);
        endpoint.publish("/dossier-patient");
        return endpoint;
    }
}
