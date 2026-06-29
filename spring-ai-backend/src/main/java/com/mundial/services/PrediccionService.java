package com.mundial.services;

import com.mundial.dto.DestacadosDTO;
import com.mundial.dto.GoleadorDTO;
import com.mundial.dto.GrupoDTO;
import com.mundial.dto.MetricasDTO;
import com.mundial.dto.PartidoDTO;
import com.mundial.dto.PosicionDTO;
import com.mundial.dto.VallaDTO;
import com.mundial.dto.BracketPartidoDTO;
import com.mundial.models.Prediccion;
import com.mundial.models.Equipo;
import com.mundial.models.Partido;
import com.mundial.repositories.EquipoRepository;
import com.mundial.repositories.GolRepository;
import com.mundial.repositories.PartidoRepository;
import com.mundial.repositories.PrediccionRepository;
import com.mundial.dto.GolPartidoDTO;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Lógica de consulta: expone partidos, ranking Elo y métricas de desempeño.
 */
@Service
public class PrediccionService {

    private final PartidoRepository partidoRepo;
    private final EquipoRepository equipoRepo;
    private final PrediccionRepository prediccionRepo;
    private final GolRepository golRepo;

    public PrediccionService(PartidoRepository partidoRepo,
                             EquipoRepository equipoRepo,
                             PrediccionRepository prediccionRepo,
                             GolRepository golRepo) {
        this.partidoRepo = partidoRepo;
        this.equipoRepo = equipoRepo;
        this.prediccionRepo = prediccionRepo;
        this.golRepo = golRepo;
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

    /**
     * Calcula la tabla de posiciones REAL de cada grupo, solo con partidos
     * FINALIZADOS. Se computa al vuelo desde los partidos, así que se mantiene
     * actualizada automáticamente con cada corrida del pipeline.
     *
     * El grupo se toma del campo 'ronda' del partido (p. ej. "Group A"); solo
     * se consideran partidos de fase de grupos (ronda que empieza con "Group").
     * Orden: puntos, luego diferencia de gol, luego goles a favor, luego nombre.
     */
    public List<GrupoDTO> tablasDeGrupos() {
        // Acumulador: grupo -> (equipo -> stats mutables)
        Map<String, Map<String, int[]>> acc = new LinkedHashMap<>();
        // stats[]: 0=pts 1=PJ 2=G 3=E 4=P 5=GF 6=GC

        List<Partido> todos = partidoRepo.findAllOrderByFecha();

        // PASADA 1: registrar TODOS los equipos de cada grupo (jueguen o no),
        // para que la tabla muestre las 4 selecciones desde el inicio, en cero.
        for (Partido p : todos) {
            String ronda = p.getRonda();
            if (ronda == null || !ronda.startsWith("Group")) continue;
            String grupo = ronda.replace("Group", "").trim();
            Map<String, int[]> tabla = acc.computeIfAbsent(grupo, k -> new LinkedHashMap<>());
            tabla.computeIfAbsent(p.getLocal().getNombre(), k -> new int[7]);
            tabla.computeIfAbsent(p.getVisitante().getNombre(), k -> new int[7]);
        }

        // PASADA 2: sumar los resultados solo de los partidos FINALIZADOS.
        for (Partido p : todos) {
            String ronda = p.getRonda();
            if (ronda == null || !ronda.startsWith("Group")) continue;
            if (!"FINALIZADO".equals(p.getEstado())) continue;
            if (p.getGolesLocal() == null || p.getGolesVisitante() == null) continue;

            String grupo = ronda.replace("Group", "").trim();
            String local = p.getLocal().getNombre();
            String visita = p.getVisitante().getNombre();
            int gl = p.getGolesLocal();
            int gv = p.getGolesVisitante();

            Map<String, int[]> tabla = acc.get(grupo);
            int[] sl = tabla.get(local);
            int[] sv = tabla.get(visita);

            sl[1]++; sv[1]++;                 // PJ
            sl[5] += gl; sl[6] += gv;         // GF/GC local
            sv[5] += gv; sv[6] += gl;         // GF/GC visitante

            if (gl > gv) {                    // gana local
                sl[0] += 3; sl[2]++; sv[4]++;
            } else if (gl < gv) {             // gana visitante
                sv[0] += 3; sv[2]++; sl[4]++;
            } else {                          // empate
                sl[0]++; sv[0]++; sl[3]++; sv[3]++;
            }
        }

        // Construir DTOs ordenados
        List<GrupoDTO> resultado = new ArrayList<>();
        acc.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())                          // grupos A..L
                .forEach(entry -> {
                    String grupo = entry.getKey();
                    List<PosicionDTO> filas = new ArrayList<>();
                    entry.getValue().forEach((equipo, s) -> filas.add(
                            new PosicionDTO(equipo, s[0], s[1], s[2], s[3],
                                    s[4], s[5], s[6], s[5] - s[6])));
                    filas.sort(Comparator
                            .comparingInt(PosicionDTO::puntos).reversed()
                            .thenComparing(Comparator.comparingInt(PosicionDTO::diferencia).reversed())
                            .thenComparing(Comparator.comparingInt(PosicionDTO::golesFavor).reversed())
                            .thenComparing(PosicionDTO::equipo));
                    resultado.add(new GrupoDTO(grupo, filas));
                });
        return resultado;
    }

    /**
     * Tabla de goleadores (top 20). Autogoles excluidos en la consulta.
     */
    public List<GoleadorDTO> tablaGoleadores() {
        return golRepo.tablaGoleadores().stream()
                .limit(20)
                .map(r -> new GoleadorDTO(
                        (String) r[0],
                        (String) r[1],
                        ((Number) r[2]).intValue()))
                .toList();
    }

    /** Goles de un partido, marcados como local (L) o visitante (V). */
    public List<GolPartidoDTO> golesDePartido(Integer partidoId) {
        return golRepo.golesDePartido(partidoId).stream()
                .map(r -> new GolPartidoDTO(
                        (String) r[0],                 // lado L/V
                        (String) r[1],                 // jugador
                        (String) r[2],                 // minuto
                        r[3] != null && (Boolean) r[3] // enContra
                ))
                .toList();
    }

    private static final java.util.Set<String> RONDAS_ELIM =
        java.util.Set.of("R32","R16","QF","SF","FINAL","3RD");

    /** Partidos de eliminatoria con equipos definidos, para el cuadro (bracket). */
    public List<BracketPartidoDTO> bracket() {
        return partidoRepo.findAllOrderByFecha().stream()
            .filter(p -> p.getRonda() != null && RONDAS_ELIM.contains(p.getRonda()))
            .map(p -> {
                Prediccion pr = p.getPrediccion();
                int matchId = (p.getApiFixtureId() != null)
                        ? p.getApiFixtureId() - 20260000 : p.getId();
                String ganador = null;
                if ("FINALIZADO".equals(p.getEstado())
                        && p.getGolesLocal() != null && p.getGolesVisitante() != null) {
                    if (p.getGolesLocal() > p.getGolesVisitante())
                        ganador = p.getLocal().getNombre();
                    else if (p.getGolesLocal() < p.getGolesVisitante())
                        ganador = p.getVisitante().getNombre();
                }
                return new BracketPartidoDTO(
                    matchId,
                    p.getRonda(),
                    p.getLocal().getNombre(),
                    p.getVisitante().getNombre(),
                    p.getEstado(),
                    p.getGolesLocal(),
                    p.getGolesVisitante(),
                    pr != null ? pr.getProbLocal() : null,
                    pr != null ? pr.getProbEmpate() : null,
                    pr != null ? pr.getProbVisitante() : null,
                    pr != null ? pr.getMarcadorProbable() : null,
                    pr != null ? pr.getResultadoPredicho() : null,
                    p.getResultadoReal(),
                    ganador
                );
            })
            .toList();
    }

    /**
     * Tabla de valla menos vencida POR SELECCIÓN (no por arquero: la fuente no
     * provee alineaciones). Cuenta goles en contra y vallas invictas en partidos
     * finalizados. Orden: menos goles en contra, luego más vallas invictas.
     */
    public List<VallaDTO> tablaVallas() {
        Map<String, int[]> acc = new LinkedHashMap<>();  // equipo -> [PJ, GC, invictas]

        for (Partido p : partidoRepo.findAllOrderByFecha()) {
            if (!"FINALIZADO".equals(p.getEstado())) continue;
            if (p.getGolesLocal() == null || p.getGolesVisitante() == null) continue;

            String local = p.getLocal().getNombre();
            String visita = p.getVisitante().getNombre();
            int gl = p.getGolesLocal();
            int gv = p.getGolesVisitante();

            int[] sl = acc.computeIfAbsent(local, k -> new int[3]);
            int[] sv = acc.computeIfAbsent(visita, k -> new int[3]);
            sl[0]++; sv[0]++;            // PJ
            sl[1] += gv;                 // goles en contra del local = goles del visitante
            sv[1] += gl;                 // goles en contra del visitante = goles del local
            if (gv == 0) sl[2]++;        // local mantuvo la valla invicta
            if (gl == 0) sv[2]++;        // visitante mantuvo la valla invicta
        }

        List<VallaDTO> filas = new ArrayList<>();
        acc.forEach((equipo, s) -> filas.add(new VallaDTO(equipo, s[0], s[1], s[2])));
        filas.sort(Comparator
                .comparingInt(VallaDTO::golesEnContra)
                .thenComparing(Comparator.comparingInt(VallaDTO::vallasInvictas).reversed())
                .thenComparing(VallaDTO::equipo));
        return filas;
    }

    /**
     * Datos resaltantes del torneo hasta ahora, calculados al vuelo.
     */
    public DestacadosDTO datosDestacados() {
        int totalGoles = 0, partidos = 0, vallasInvictas = 0;
        int maxGoles = -1; String partidoMasGoles = "—";
        int maxDif = -1;   String mayorGoleada = "—";

        for (Partido p : partidoRepo.findAllOrderByFecha()) {
            if (!"FINALIZADO".equals(p.getEstado())) continue;
            if (p.getGolesLocal() == null || p.getGolesVisitante() == null) continue;

            int gl = p.getGolesLocal(), gv = p.getGolesVisitante();
            int suma = gl + gv, dif = Math.abs(gl - gv);
            partidos++;
            totalGoles += suma;
            if (gl == 0) vallasInvictas++;
            if (gv == 0) vallasInvictas++;

            String etiqueta = p.getLocal().getNombre() + " " + gl + "-" + gv + " "
                    + p.getVisitante().getNombre();
            if (suma > maxGoles) { maxGoles = suma; partidoMasGoles = etiqueta + " (" + suma + " goles)"; }
            if (dif > maxDif)    { maxDif = dif;   mayorGoleada = etiqueta + " (+" + dif + ")"; }
        }

        double promedio = partidos > 0
                ? BigDecimal.valueOf((double) totalGoles / partidos)
                    .setScale(2, RoundingMode.HALF_UP).doubleValue()
                : 0.0;

        // Goleador top desde la tabla de goleadores
        String goleadorTop = "—";
        List<GoleadorDTO> gol = tablaGoleadores();
        if (!gol.isEmpty()) {
            GoleadorDTO g = gol.get(0);
            goleadorTop = g.jugador() + " (" + g.goles() + ")";
        }

        return new DestacadosDTO(totalGoles, partidos, promedio,
                partidoMasGoles, mayorGoleada, goleadorTop, vallasInvictas);
    }

    private long toLong(Object o) {
        return o == null ? 0L : ((Number) o).longValue();
    }

    private double toDouble(Object o) {
        return o == null ? 0.0 : BigDecimal.valueOf(((Number) o).doubleValue())
                .setScale(4, RoundingMode.HALF_UP).doubleValue();
    }
}