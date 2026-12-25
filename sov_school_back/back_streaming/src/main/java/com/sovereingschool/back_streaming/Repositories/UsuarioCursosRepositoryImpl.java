package com.sovereingschool.back_streaming.Repositories;

import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;

import com.sovereingschool.back_streaming.Models.StatusClase;
import com.sovereingschool.back_streaming.Models.UsuarioCursos;

@Repository
public class UsuarioCursosRepositoryImpl implements UsuarioCursosRepositoryCustom {

    private final MongoTemplate mongoTemplate;

    public UsuarioCursosRepositoryImpl(MongoTemplate mongoTemplate) {
        this.mongoTemplate = mongoTemplate;
    }

    @Override
    public void updateProgress(Long idUsuario, Long idCurso, Long idClase, int segmentIndex) {
        Query query = new Query(Criteria.where("idUsuario").is(idUsuario)
                .and("cursos.idCurso").is(idCurso)
                .and("cursos.clases.idClase").is(idClase));

        Update addSegmentUpdate = new Update()
                .addToSet("cursos.$[course].clases.$[class].progress", segmentIndex)
                .filterArray(Criteria.where("course.idCurso").is(idCurso))
                .filterArray(Criteria.where("class.idClase").is(idClase));

        mongoTemplate.updateFirst(query, addSegmentUpdate, UsuarioCursos.class);

        Query readQuery = new Query(Criteria.where("idUsuario").is(idUsuario));
        readQuery.fields().include("cursos");

        UsuarioCursos usuarioCursos = mongoTemplate.findOne(readQuery, UsuarioCursos.class);
        if (usuarioCursos == null || usuarioCursos.getCursos() == null) {
            return;
        }

        StatusClase targetClase = usuarioCursos.getCursos().stream()
                .filter(curso -> idCurso.equals(curso.getIdCurso()) && curso.getClases() != null)
                .flatMap(curso -> curso.getClases().stream())
                .filter(clase -> idClase.equals(clase.getIdClase()))
                .findFirst()
                .orElse(null);

        if (targetClase == null || targetClase.isCompleted()) {
            return;
        }

        if (targetClase.getProgressPercentage() >= 100.0) {
            Update markCompletedUpdate = new Update()
                    .set("cursos.$[course].clases.$[class].completed", true)
                    .filterArray(Criteria.where("course.idCurso").is(idCurso))
                    .filterArray(Criteria.where("class.idClase").is(idClase));

            mongoTemplate.updateFirst(query, markCompletedUpdate, UsuarioCursos.class);
        }
    }

}
