package com.tdem.logistica.modules.presupuestos;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Envio a la aplicacion web de Apps Script de la hoja de PyC (DEC-L123,
 * {@code scripts/apps_script/hoja_pyc_presupuestos.gs}). Apps Script responde
 * el POST con un 302 a googleusercontent: hay que seguirlo para leer la
 * respuesta. La clave compartida va en el cuerpo (Apps Script no lee
 * cabeceras). Sin HOJA_PYC_URL no se envia nada (queda en cola).
 */
@Component
public class AppsScriptHojaPyc implements ClienteHojaPyc {

    private final String url;
    private final String secreto;
    private final ObjectMapper json;
    private final RestClient http;

    public AppsScriptHojaPyc(@Value("${app.hoja-pyc.url:}") String url,
                             @Value("${app.hoja-pyc.secreto:}") String secreto,
                             ObjectMapper json) {
        this.url = url;
        this.secreto = secreto;
        this.json = json;
        HttpClient cliente = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(cliente);
        fabrica.setReadTimeout(Duration.ofSeconds(60));
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    @Override
    public boolean configurado() {
        return url != null && !url.isBlank() && secreto != null && !secreto.isBlank();
    }

    @Override
    public void enviar(Map<String, Object> datos) {
        Map<String, Object> cuerpo = new HashMap<>(datos);
        cuerpo.put("secreto", secreto);
        String respuesta;
        try {
            respuesta = http.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json.writeValueAsString(cuerpo))
                    .retrieve()
                    .body(String.class);
        } catch (RestClientResponseException e) {
            throw new HojaNoActualizada("La hoja respondio " + e.getStatusCode().value() + ": "
                    + recortar(e.getResponseBodyAsString()));
        } catch (RestClientException e) {
            throw new HojaNoActualizada("No se pudo conectar con la hoja: " + recortar(e.getMessage()));
        }
        JsonNode r;
        try {
            r = json.readTree(respuesta == null ? "" : respuesta);
        } catch (RuntimeException e) {
            // Sin JSON: suele ser la pagina de inicio de sesion de Google (acceso mal configurado).
            throw new HojaNoActualizada("La hoja no respondio como se esperaba: " + recortar(respuesta));
        }
        if (r == null || !r.path("ok").asBoolean(false)) {
            throw new HojaNoActualizada("La hoja rechazo el envio: "
                    + recortar(r == null ? respuesta : r.path("error").asString(respuesta)));
        }
    }

    private static String recortar(String s) {
        return s == null ? "" : s.length() > 500 ? s.substring(0, 500) : s;
    }
}
