package tn.atlas.sante.orch.soap;

import org.apache.cxf.jaxws.JaxWsProxyFactoryBean;
import org.apache.cxf.phase.AbstractPhaseInterceptor;
import org.apache.cxf.phase.Phase;
import org.apache.cxf.message.Message;
import org.apache.cxf.endpoint.Client;
import org.apache.cxf.frontend.ClientProxy;
import org.apache.cxf.transport.http.HTTPConduit;
import org.apache.cxf.transports.http.configuration.HTTPClientPolicy;
import org.slf4j.MDC;
import tn.atlas.sante.orch.security.KeycloakBearerTokenProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Configuration
public class SoapClientConfig {

    @Bean
    public SoapModels.DossierPatientPort dossierPatientPort(
            @Value("${clients.soap-url}") String url,
            @Value("${clients.timeout.connect:2s}") java.time.Duration connectTimeout,
            @Value("${clients.timeout.read:5s}") java.time.Duration readTimeout,
            KeycloakBearerTokenProvider bearerTokenProvider) {
        JaxWsProxyFactoryBean factory = new JaxWsProxyFactoryBean();
        factory.setServiceClass(SoapModels.DossierPatientPort.class);
        factory.setAddress(url);
        factory.getOutInterceptors().add(new AbstractPhaseInterceptor<Message>(Phase.PRE_PROTOCOL) {
            @Override
            public void handleMessage(Message message) {
                String token = bearerTokenProvider.currentToken();
                Map<String, List<String>> headers = new HashMap<>();
                Object existing = message.get(Message.PROTOCOL_HEADERS);
                if (existing instanceof Map<?, ?> existingHeaders) {
                    existingHeaders.forEach((key, value) -> {
                        if (key instanceof String name && value instanceof List<?> values) {
                            headers.put(name, values.stream().filter(String.class::isInstance)
                                    .map(String.class::cast).toList());
                        }
                    });
                }
                if (token != null) {
                    headers.put("Authorization", List.of("Bearer " + token));
                }
                String correlationId = MDC.get("correlationId");
                if (correlationId != null) {
                    headers.put("X-Correlation-ID", List.of(correlationId));
                }
                message.put(Message.PROTOCOL_HEADERS, headers);
            }
        });
        SoapModels.DossierPatientPort port = (SoapModels.DossierPatientPort) factory.create();
        Client client = ClientProxy.getClient(port);
        if (client.getConduit() instanceof HTTPConduit conduit) {
            HTTPClientPolicy policy = new HTTPClientPolicy();
            policy.setConnectionTimeout(connectTimeout.toMillis());
            policy.setReceiveTimeout(readTimeout.toMillis());
            conduit.setClient(policy);
        }
        return port;
    }
}
