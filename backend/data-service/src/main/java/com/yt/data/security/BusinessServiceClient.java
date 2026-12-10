package com.yt.data.security;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import javax.net.ssl.*;
import java.net.*;
import java.io.IOException;
import java.security.GeneralSecurityException;

@Component
public class BusinessServiceClient {
    private final Environment environment;
    public BusinessServiceClient(Environment environment) { this.environment=environment; }

    public JsonNode exchange(String service,String path,HttpMethod method,Object body) {
        if (!service.equals("ai-service") && !service.equals("curriculum-service")) throw new IllegalArgumentException("业务服务无效");
        String trust=environment.getProperty("BUSINESS_TRUST_STORE");
        if(trust==null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"业务服务信任证书未配置");
        try {
            SSLContext tls=AuthorizationClient.mutualTls(environment.getRequiredProperty("authorization.client.key-store"),
                    environment.getRequiredProperty("authorization.client.key-store-password").toCharArray(),trust,
                    environment.getRequiredProperty("BUSINESS_TRUST_PASSWORD").toCharArray());
            SimpleClientHttpRequestFactory factory=new SimpleClientHttpRequestFactory() {
                @Override protected void prepareConnection(HttpURLConnection c,String m) throws IOException {
                    super.prepareConnection(c,m);
                    ((HttpsURLConnection)c).setSSLSocketFactory(tls.getSocketFactory());
                    c.setInstanceFollowRedirects(false);
                }
            };
            factory.setConnectTimeout(4000);
            int readTimeout = 55000;
            if (service.equals("ai-service") && method == HttpMethod.POST)
                readTimeout = path.endsWith("/course-proposal") ? 100000 : 200000;
            factory.setReadTimeout(readTimeout);
            HttpHeaders headers=new HttpHeaders(); headers.setContentType(MediaType.APPLICATION_JSON);
            return new RestTemplate(factory).exchange("https://"+service+":8443"+path,method,new HttpEntity<>(body,headers),JsonNode.class).getBody();
        } catch(HttpStatusCodeException error) {
            throw new ResponseStatusException(error.getStatusCode(),"业务请求未完成");
        } catch(IOException | GeneralSecurityException | RestClientException error) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"业务服务不可用");
        }
    }
}
