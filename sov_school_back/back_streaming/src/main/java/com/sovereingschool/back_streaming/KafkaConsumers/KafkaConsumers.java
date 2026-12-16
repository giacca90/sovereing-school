package com.sovereingschool.back_streaming.KafkaConsumers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import com.sovereingschool.back_common.Models.Curso;
import com.sovereingschool.back_common.Models.Usuario;
import com.sovereingschool.back_streaming.Services.UsuarioCursosService;

@Component
public class KafkaConsumers {
    private final UsuarioCursosService usuarioCursosService;

    private final Logger logger = LoggerFactory.getLogger(KafkaConsumers.class);

    public KafkaConsumers(UsuarioCursosService usuarioCursosService) {
        this.usuarioCursosService = usuarioCursosService;
    }

    @KafkaListener(topics = "sovschool.curso.stream.deleteClase", groupId = "${spring.kafka.consumer.group-id:sovschool-back-stream-group}")
    public void consumirBorrarClaseStream(String payload) {
        if (payload == null || payload.isBlank()) {
            logger.error("Mensaje vacío recibido en sovschool.curso.stream.deleteClase");
            return;
        }

        String[] parts = payload.split(":", 2);
        if (parts.length < 2) {
            logger.error("Formato de payload inválido en sovschool.curso.stream.deleteClase: {}", payload);
            return;
        }

        try {
            Long idCurso = Long.parseLong(parts[0].trim());
            Long idClase = Long.parseLong(parts[1].trim());

            boolean deleted = this.usuarioCursosService.deleteClase(idCurso, idClase);
            if (deleted) {
                logger.info("Clase borrada con éxito en streaming vía Kafka (curso={}, clase={})", idCurso, idClase);
            } else {
                logger.warn("deleteClase devolvió false en streaming vía Kafka (curso={}, clase={})", idCurso, idClase);
            }
        } catch (NumberFormatException e) {
            logger.error("IDs numéricos inválidos en payload '{}': {}", payload, e.getMessage());
        } catch (Exception e) {
            String causeMessage = (e.getCause() != null) ? e.getCause().toString() : e.getMessage();
            logger.error("Error en borrar la clase en streaming vía Kafka para payload '{}': {}", payload, causeMessage,
                    e);
        }
    }

    @KafkaListener(topics = "sovschool.curso.stream.deleteCurso", groupId = "${spring.kafka.consumer.group-id:sovschool-back-stream-group}")
    public void consumirBorrarCursoStream(
            @Payload String payload,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(name = KafkaHeaders.RECEIVED_PARTITION, required = false) Integer partition,
            @Header(name = KafkaHeaders.OFFSET, required = false) Long offset) {
        logger.info("Recibido evento borrarCursoStream key={} partition={} offset={} payload={}",
                key, partition, offset, payload);

        if (payload == null || payload.isBlank()) {
            logger.error("Mensaje vacío recibido en sovschool.curso.stream.deleteCurso");
            return;
        }

        try {
            Long id = Long.parseLong(payload.trim());

            var resultado = this.usuarioCursosService.deleteCurso(id);
            logger.info("Curso borrado con éxito en streaming vía Kafka (cursoId={}, resultado={})",
                    id, resultado);
        } catch (NumberFormatException e) {
            logger.error("ID de curso numérico inválido en payload '{}': {}", payload, e.getMessage());
        } catch (Exception e) {
            logger.error("Error al borrar el curso en streaming vía Kafka para payload '{}': {}",
                    payload, e.getMessage(), e);
        }
    }

    @KafkaListener(topics = "sovschool.usuario.stream.borrar", groupId = "${spring.kafka.consumer.group-id:sovschool-back-stream-group}")
    public void consumirBorrarUsuarioStream(
            @Payload String payload,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(name = KafkaHeaders.RECEIVED_PARTITION, required = false) Integer partition,
            @Header(name = KafkaHeaders.OFFSET, required = false) Long offset) {
        logger.info("Recibido evento borrarUsuarioStream key={} partition={} offset={} payload={}",
                key, partition, offset, payload);

        if (payload == null || payload.isBlank()) {
            logger.error("Mensaje vacío recibido en sovschool.usuario.stream.borrar");
            return;
        }

        try {
            Long id = Long.parseLong(payload.trim());

            var resultado = this.usuarioCursosService.deleteUsuarioCursos(id);
            logger.info("Usuario borrado con éxito en streaming vía Kafka (usuarioId={}, resultado={})",
                    id, resultado);
        } catch (NumberFormatException e) {
            logger.error("ID de usuario numérico inválido en payload '{}': {}", payload, e.getMessage());
        } catch (Exception e) {
            String causeMessage = (e.getCause() != null) ? e.getCause().toString() : e.getMessage();
            logger.error("Error al eliminar el usuario del stream vía Kafka para payload '{}': {}",
                    payload, causeMessage, e);
        }
    }

    @KafkaListener(topics = "sovschool.curso.stream.actualizar", groupId = "${spring.kafka.consumer.group-id:sovschool-back-stream-group}")
    public void onActualizarCursoStream(
            @Payload Curso curso,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(name = KafkaHeaders.RECEIVED_PARTITION, required = false) Integer partition,
            @Header(name = KafkaHeaders.OFFSET, required = false) Long offset) {
        try {
            logger.info("Recibido evento actualizarCursoStream key={} partition={} offset={} cursoId={}",
                    key, partition, offset, curso != null ? curso.getIdCurso() : null);

            if (curso == null) {
                logger.error("Evento de actualización de streaming recibido con payload nulo");
                return;
            }

            this.usuarioCursosService.actualizarCursoStream(curso);
            logger.info("Curso stream actualizado con éxito para cursoId={}", curso.getIdCurso());
        } catch (RuntimeException e) {
            logger.error("Error en runtime al actualizar el stream del curso {}: {}",
                    curso != null ? curso.getIdCurso() : null, e.getMessage(), e);
        } catch (Exception e) {
            logger.error("Error en actualizar el stream del curso {}: {}",
                    curso != null ? curso.getIdCurso() : null,
                    e.getCause() != null ? e.getCause().toString() : e.getMessage(), e);
        }
    }

    @KafkaListener(topics = "sovschool.usuario.stream.crear", groupId = "${spring.kafka.consumer.group-id:sovschool-back-stream-group}")
    public void onNuevoUsuarioStream(
            @Payload Usuario usuario,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(name = KafkaHeaders.RECEIVED_PARTITION, required = false) Integer partition,
            @Header(name = KafkaHeaders.OFFSET, required = false) Long offset) {
        try {
            logger.info("Recibido evento nuevoUsuarioStream key={} partition={} offset={} usuarioId={}",
                    key, partition, offset, usuario != null ? usuario.getIdUsuario() : null);

            if (usuario == null) {
                logger.error("Evento de creación de usuario en streaming recibido con payload nulo");
                return;
            }

            var resultado = this.usuarioCursosService.addNuevoUsuario(usuario);
            logger.info("Nuevo usuario insertado con éxito en streaming para usuarioId={} resultado={}",
                    usuario.getIdUsuario(), resultado);
        } catch (RuntimeException e) {
            logger.error("Error en runtime al crear el usuario en el stream {}: {}",
                    usuario != null ? usuario.getIdUsuario() : null, e.getMessage(), e);
        } catch (Exception e) {
            logger.error("Error en crear el usuario en el stream {}: {}",
                    usuario != null ? usuario.getIdUsuario() : null,
                    e.getCause() != null ? e.getCause().toString() : e.getMessage(), e);
        }
    }

}
