package com.sovereingschool.back_streaming.Models;

import java.io.Serializable;
import java.util.List;

// Importaciones específicas para MongoDB
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@Builder
@Document(collection = "status_cursos") // Define la colección en Mongo
// Creamos un índice compuesto: idUsuario + idCurso.
// Esto hace que buscar el progreso de un alumno en un curso sea ultra rápido.
@CompoundIndex(name = "user_course_idx", def = "{'idUsuario': 1, 'idCurso': 1}", unique = true)
public class StatusCurso implements Serializable {

    @Id
    private String id; // El ID interno de MongoDB (se genera automáticamente)

    private Long idUsuario; // Necesario para saber de quién es el progreso

    private Long idCurso; // El ID del curso al que pertenece este progreso

    private List<StatusClase> clases;

    public StatusCurso(String id, Long idUsuario, Long idCurso, List<StatusClase> clases) {
        this.id = id;
        this.idUsuario = idUsuario;
        this.idCurso = idCurso;
        this.clases = clases;
    }

    public double getProgressPercentage() {
        if (clases.isEmpty()) {
            return 0.0;
        }
        double suma = 0.0;
        for (StatusClase clase : clases) {
            suma += clase.getProgressPercentage();
        }
        double calculation = suma / clases.size();
        return Math.min(calculation, 100.0);
    }

}