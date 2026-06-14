package com.mundial.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.util.List;

/**
 * Resuelve la convivencia de varios proveedores de LLM en el classpath.
 *
 * Al tener los starters de Ollama y Anthropic juntos, Spring crea más de un
 * bean ChatModel. Aquí seleccionamos explícitamente cuál usar según el perfil
 * activo (LLM_PROVIDER), evitando el error de "expected single matching bean".
 *
 * Si no hay ningún ChatModel (p. ej. faltan credenciales), construimos un
 * ChatClient.Builder nulo controlado para que la app arranque igual y el
 * servicio degrade a su análisis determinístico.
 */
@Configuration
public class LlmConfig {

    private static final Logger log = LoggerFactory.getLogger(LlmConfig.class);

    @Bean
    public ChatClient.Builder chatClientBuilder(
            ObjectProvider<ChatModel> chatModels,
            Environment env) {

        List<ChatModel> disponibles = chatModels.stream().toList();
        String[] perfiles = env.getActiveProfiles();
        String perfil = perfiles.length > 0 ? perfiles[0] : "ollama";

        if (disponibles.isEmpty()) {
            log.warn("No hay ningún ChatModel disponible. El análisis IA degradará "
                    + "a modo determinístico.");
            // ChatClient necesita un ChatModel; devolvemos uno que lanza excepción
            // controlada (capturada por el servicio) para no romper el arranque.
            return ChatClient.builder(new ChatModelNoDisponible());
        }

        ChatModel elegido = seleccionarPorPerfil(disponibles, perfil);
        log.info("LLM activo: perfil='{}' -> {}", perfil,
                elegido.getClass().getSimpleName());
        return ChatClient.builder(elegido);
    }

    private ChatModel seleccionarPorPerfil(List<ChatModel> modelos, String perfil) {
        String clave = switch (perfil) {
            case "claude" -> "anthropic";
            case "gemini" -> "vertex";
            default -> "ollama";
        };
        return modelos.stream()
                .filter(m -> m.getClass().getName().toLowerCase().contains(clave))
                .findFirst()
                .orElse(modelos.get(0));  // fallback: el primero disponible
    }
}
