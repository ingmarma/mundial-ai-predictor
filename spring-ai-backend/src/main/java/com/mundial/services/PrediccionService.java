package com.mundial.services;

import com.mundial.dto.MetricasDTO;
import com.mundial.dto.PartidoDTO;
import com.mundial.models.Equipo;
import com.mundial.models.Partido;
import com.mundial.repositories.EquipoRepository;
import com.mundial.repositories.PartidoRepository;
import com.mundial.repositories.PrediccionRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * Lógica de consulta: expone partidos, ranking Elo y métricas de desempeño.
 */
@Service
public class PrediccionService {

    private final PartidoRepository partidoRepo;
    private final EquipoRepository equipoRepo;
    private final PrediccionRepository prediccionRepo;

    public PrediccionService(PartidoRepository partidoRepo,
                             EquipoRepository equipoRepo,
                             PrediccionRepository prediccionRepo) {
        this.partidoRepo = partidoRepo;
        this.equipoRepo = equipoRepo;
        this.prediccionRepo = prediccionRepo;
    }

    public List<PartidoDTO> listarPartidos() {
        return partidoRepo.findAllOrderByFecha().stream()
                .map(PartidoDTO::de)
                .toList();
    }

    public List<PartidoDTO> listarPorEstado(String estado) {
        return partidoRepo.findByEstadoOrderByFechaAsc(estado).stream()
                .map(PartidoDTO::de)
                .toList();
    }

    public Partido buscarPartido(Integer id) {
        return partidoRepo.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Partido no encontrado: " + id));
    }

    public List<Equipo> rankingElo() {
        return equipoRepo.findAllByOrderByEloActualDesc();
    }

    public MetricasDTO metricas() {
        Object[] r = prediccionRepo.metricasGlobales();
        // El SQL nativo devuelve una fila; según driver puede venir anidada.
        Object[] fila = (r.length == 1 && r[0] instanceof Object[]) ? (Object[]) r[0] : r;

        long evaluadas = toLong(fila[0]);
        long aciertos1x2 = toLong(fila[1]);
        long aciertosMarcador = toLong(fila[2]);
        double brierMedio = toDouble(fila[3]);
        double precision = evaluadas > 0
                ? BigDecimal.valueOf(100.0 * aciertos1x2 / evaluadas)
                    .setScale(1, RoundingMode.HALF_UP).doubleValue()
                : 0.0;

        return new MetricasDTO(evaluadas, aciertos1x2, aciertosMarcador, precision, brierMedio);
    }

    private long toLong(Object o) {
        return o == null ? 0L : ((Number) o).longValue();
    }

    private double toDouble(Object o) {
        return o == null ? 0.0 : BigDecimal.valueOf(((Number) o).doubleValue())
                .setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}
