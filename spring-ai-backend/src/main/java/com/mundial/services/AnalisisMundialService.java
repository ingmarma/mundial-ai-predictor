package com.mundial.services;

import com.mundial.models.Partido;
import com.mundial.models.Prediccion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.Map;

/**
 * AnalisisMundialService — la capa de inteligencia del sistema.
 *
 * Toma las probabilidades calculadas por el motor matemático (almacenadas en la BD
 * por el pipeline de Python) y las inyecta en un prompt dinámico hacia el LLM activo
 * (Ollama en local, Claude/Gemini en producción) para generar una narrativa táctica.
 *
 * El proveedor se conmuta vía application.yml sin tocar este código: Spring AI
 * inyecta el ChatClient.Builder del modelo configurado.
 */
@Service
public class AnalisisMundialService {

    private static final Logger log = LoggerFactory.getLogger(AnalisisMundialService.class);

    private final ChatClient chatClient;

    @Value("classpath:/prompts/analisis-tactico.st")
    private Resource plantillaAnalisis;

    public AnalisisMundialService(ChatClient.Builder chatClientBuilder) {
        // El builder ya viene configurado con el proveedor activo (Ollama/Claude).
        this.chatClient = chatClientBuilder.build();
    }

    /**
     * Genera el análisis táctico de un partido inyectando sus datos estadísticos
     * en el prompt. Si el LLM no está disponible, degrada con un análisis
     * determinístico (nunca rompe la respuesta de la API).
     */
    public String generarAnalisis(Partido partido) {
        Prediccion pred = partido.getPrediccion();
        if (pred == null) {
            return "Aún no hay predicción disponible para este partido.";
        }

        try {
            PromptTemplate template = new PromptTemplate(plantillaAnalisis);
            Map<String, Object> vars = construirVariables(partido, pred);
            String prompt = template.render(vars);

            log.info("Generando narrativa IA para partido #{} ({} vs {})",
                    partido.getId(), partido.getLocal().getNombre(),
                    partido.getVisitante().getNombre());

            return chatClient.prompt()
                    .user(prompt)
                    .call()
                    .content();
        } catch (Exception e) {
            log.warn("LLM no disponible ({}). Degradando a análisis determinístico.",
                    e.getMessage());
            return analisisDeterministico(partido, pred);
        }
    }

    // ------------------------------------------------------------------
    private Map<String, Object> construirVariables(Partido p, Prediccion pred) {
        Map<String, Object> v = new HashMap<>();
        v.put("local", p.getLocal().getNombre());
        v.put("visitante", p.getVisitante().getNombre());
        v.put("eloLocal", p.getLocal().getEloActual().setScale(0, RoundingMode.HALF_UP));
        v.put("eloVisitante", p.getVisitante().getEloActual().setScale(0, RoundingMode.HALF_UP));
        v.put("ronda", p.getRonda() != null ? p.getRonda() : "Fase de grupos");
        v.put("probLocal", pct(pred.getProbLocal()));
        v.put("probEmpate", pct(pred.getProbEmpate()));
        v.put("probVisitante", pct(pred.getProbVisitante()));
        v.put("xgLocal", pred.getXgLocal());
        v.put("xgVisitante", pred.getXgVisitante());
        v.put("marcadorProbable", pred.getMarcadorProbable());
        return v;
    }

    private String pct(BigDecimal prob) {
        return prob.multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP) + "%";
    }

    /**
     * Análisis de respaldo sin IA: garantiza que la API siempre responde algo
     * útil aunque el LLM esté caído. Buena práctica de resiliencia (SRE).
     */
    private String analisisDeterministico(Partido p, Prediccion pred) {
        String favorito;
        String prob;
        BigDecimal pl = pred.getProbLocal();
        BigDecimal pv = pred.getProbVisitante();
        BigDecimal pe = pred.getProbEmpate();

        if (pl.compareTo(pv) >= 0 && pl.compareTo(pe) >= 0) {
            favorito = p.getLocal().getNombre();
            prob = pct(pl);
        } else if (pv.compareTo(pe) >= 0) {
            favorito = p.getVisitante().getNombre();
            prob = pct(pv);
        } else {
            favorito = "el empate";
            prob = pct(pe);
        }

        return String.format(
                "El modelo Elo+Poisson favorece a %s con %s de probabilidad. " +
                "El marcador más probable es %s. Diferencia de ranking: %s vs %s puntos Elo.",
                favorito, prob, pred.getMarcadorProbable(),
                p.getLocal().getEloActual().setScale(0, RoundingMode.HALF_UP),
                p.getVisitante().getEloActual().setScale(0, RoundingMode.HALF_UP));
    }
}
