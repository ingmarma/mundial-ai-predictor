package com.mundial.config;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * Implementación nula de ChatModel: si no hay ningún proveedor real configurado,
 * cualquier llamada lanza una excepción que el AnalisisMundialService captura
 * para devolver su análisis determinístico. Permite que la app arranque sin
 * credenciales de LLM (útil en CI o demos sin Ollama).
 */
public class ChatModelNoDisponible implements ChatModel {

    @Override
    public ChatResponse call(Prompt prompt) {
        throw new IllegalStateException(
                "No hay proveedor LLM configurado (revisa LLM_PROVIDER y credenciales).");
    }
}
