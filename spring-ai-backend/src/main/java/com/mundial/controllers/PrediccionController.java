package com.mundial.controllers;
 
import com.mundial.dto.MetricasDTO;
import com.mundial.dto.PartidoDTO;
import com.mundial.models.Equipo;
import com.mundial.models.Partido;
import com.mundial.services.AnalisisMundialService;
import com.mundial.services.PrediccionService;
import org.springframework.web.bind.annotation.*;
 
import java.util.List;
 
/**
 * API REST del Mundial AI Predictor.
 *
 * Endpoints:
 *   GET /api/predicciones                  -> todos los partidos + predicción
 *   GET /api/predicciones/estado/{estado}  -> filtra por PROGRAMADO|FINALIZADO|EN_VIVO
 *   GET /api/predicciones/{id}/analisis     -> narrativa táctica IA de un partido
 *   GET /api/ranking                        -> ranking Elo de selecciones
 *   GET /api/metricas                       -> precisión global del modelo
 */
@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "*")  // demo: permitir dashboard local / Sheets
public class PrediccionController {
 
    private final PrediccionService prediccionService;
    private final AnalisisMundialService analisisService;
 
    public PrediccionController(PrediccionService prediccionService,
                                AnalisisMundialService analisisService) {
        this.prediccionService = prediccionService;
        this.analisisService = analisisService;
    }
 
    @GetMapping("/predicciones")
    public List<PartidoDTO> predicciones() {
        return prediccionService.listarPartidos();
    }
 
    @GetMapping("/predicciones/estado/{estado}")
    public List<PartidoDTO> porEstado(@PathVariable String estado) {
        return prediccionService.listarPorEstado(estado.toUpperCase());
    }
 
    @GetMapping("/predicciones/{id}/analisis")
    public PartidoDTO analisis(@PathVariable Integer id) {
        Partido p = prediccionService.buscarPartido(id);
        String narrativa = analisisService.generarAnalisis(p);
        return PartidoDTO.de(p, narrativa);
    }
 
    @GetMapping("/ranking")
    public List<Equipo> ranking() {
        return prediccionService.rankingElo();
    }
 
    @GetMapping("/grupos")
    public List<com.mundial.dto.GrupoDTO> grupos() {
        return prediccionService.tablasDeGrupos();
    }
 
    @GetMapping("/goleadores")
    public List<com.mundial.dto.GoleadorDTO> goleadores() {
        return prediccionService.tablaGoleadores();
    }

    @GetMapping("/bracket")
    public List<com.mundial.dto.BracketPartidoDTO> bracket() {
        return prediccionService.bracket();
    }
 
    @GetMapping("/vallas")
    public List<com.mundial.dto.VallaDTO> vallas() {
        return prediccionService.tablaVallas();
    }
 
    @GetMapping("/destacados")
    public com.mundial.dto.DestacadosDTO destacados() {
        return prediccionService.datosDestacados();
    }
 
    @GetMapping("/metricas")
    public MetricasDTO metricas() {
        return prediccionService.metricas();
    }

    @GetMapping("/predicciones/{id}/goles")
    public List<com.mundial.dto.GolPartidoDTO> golesDePartido(@PathVariable Integer id) {
        return prediccionService.golesDePartido(id);
    }
}