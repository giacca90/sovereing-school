package com.sovereingschool.back_chat.KafkaConsumers;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sovereingschool.back_chat.Services.CursoChatService;
import com.sovereingschool.back_common.Exceptions.InternalServerException;
import com.sovereingschool.back_common.Models.Curso;
import com.sovereingschool.back_common.Models.Usuario;

import jakarta.persistence.EntityNotFoundException;

@Component
public class KafkaConsumers {
    private final CursoChatService cursoChatService;

    private final Logger logger = LoggerFactory.getLogger(KafkaConsumers.class);

    public KafkaConsumers(CursoChatService cursoChatService) {
        this.cursoChatService = cursoChatService;
    }

    @KafkaListener(topics = "sovschool.curso.chat.deleteClase", groupId = "${spring.kafka.consumer.group-id:sovschool-back-chat-group}")
    public void consumirBorrarClaseChat(String payload) {
        if (payload == null || payload.isBlank()) {
            logger.error("Mensaje vacío recibido en sovschool.curso.chat.deleteClase");
            return;
        }

        String[] parts = payload.split(":", 2);
        if (parts.length < 2) {
            logger.error("Formato de payload inválido en sovschool.curso.chat.deleteClase: {}", payload);
            return;
        }

        try {
            Long idCurso = Long.parseLong(parts[0].trim());
            Long idClase = Long.parseLong(parts[1].trim());

            this.cursoChatService.borrarClaseChat(idCurso, idClase);
            logger.info("Clase chat borrada con éxito vía Kafka (curso={}, clase={})", idCurso, idClase);
        } catch (NumberFormatException e) {
            logger.error("IDs numéricos inválidos en payload '{}': {}", payload, e.getMessage());
        } catch (EntityNotFoundException e) {
            logger.error("No se encontró la clase en chat al borrar vía Kafka ({}): {}", payload, e.getMessage());
        } catch (Exception e) {
            logger.error("Error en borrar la clase del chat vía Kafka para payload '{}': {}", payload, e.getMessage(),
                    e);
        }
    }

    @KafkaListener(topics = "sovschool.curso.chat.deleteCurso", groupId = "${spring.kafka.consumer.group-id:sovschool-back-chat-group}")
    public void consumirBorrarCursoChat(String payload) {
        if (payload == null || payload.isBlank()) {
            logger.error("Mensaje vacío recibido en sovschool.curso.chat.deleteCurso");
            return;
        }

        try {
            Long idCurso = Long.parseLong(payload.trim());

            this.cursoChatService.borrarCursoChat(idCurso);
            logger.info("Curso chat borrado con éxito vía Kafka (curso={})", idCurso);
        } catch (NumberFormatException e) {
            logger.error("ID de curso numérico inválido en payload '{}': {}", payload, e.getMessage());
        } catch (EntityNotFoundException e) {
            logger.error("No se encontró el curso en chat al borrar vía Kafka ({}): {}", payload, e.getMessage());
        } catch (Exception e) {
            logger.error("Error en borrar el chat del curso vía Kafka para payload '{}': {}", payload, e.getMessage(),
                    e);
        }
    }

    @KafkaListener(topics = "sovschool.usuario.chat.borrar", groupId = "${spring.kafka.consumer.group-id:sovschool-back-chat-group}")
    public void consumirBorrarUsuarioChat(
            @Payload String payload,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(name = KafkaHeaders.RECEIVED_PARTITION, required = false) Integer partition,
            @Header(name = KafkaHeaders.OFFSET, required = false) Long offset) {
        logger.info("Recibido evento borrarUsuarioChat key={} partition={} offset={} payload={}",
                key, partition, offset, payload);

        if (payload == null || payload.isBlank()) {
            logger.error("Mensaje vacío recibido en sovschool.usuario.chat.borrar");
            return;
        }

        try {
            Long idUsuario = Long.parseLong(payload.trim());

            this.cursoChatService.borrarUsuarioChat(idUsuario);
            logger.info("Usuario chat borrado con éxito vía Kafka (usuarioId={})", idUsuario);
        } catch (NumberFormatException e) {
            logger.error("ID de usuario numérico inválido en payload '{}': {}", payload, e.getMessage());
        } catch (EntityNotFoundException e) {
            logger.error("No se encontró el usuario en chat al borrar vía Kafka ({}): {}", payload, e.getMessage());
        } catch (Exception e) {
            logger.error("Error en borrar el chat del usuario vía Kafka para payload '{}': {}",
                    payload, e.getCause() != null ? e.getCause().toString() : e.getMessage(), e);
        }
    }

    @KafkaListener(topics = "sovschool.usuario.chat.crear", groupId = "${spring.kafka.consumer.group-id:sovschool-back-chat-group}")
    public void consumirCreaUsuarioChat(String payload) {
        if (payload == null || payload.isBlank()) {
            logger.error("Mensaje vacío recibido en sovschool.usuario.chat.crear");
            return;
        }

        ObjectMapper objectMapper = new ObjectMapper();
        try {
            Usuario usuario = objectMapper.readValue(payload, Usuario.class);
            this.cursoChatService.creaUsuarioChat(usuario);
            logger.info("Usuario chat creado con éxito vía Kafka (idUsuario={})", usuario.getIdUsuario());
        } catch (JsonProcessingException e) {
            logger.error("Error al parsear JSON del usuario en payload '{}': {}", payload, e.getMessage());
        } catch (RuntimeException e) {
            logger.error("Error de ejecución al crear usuario en chat vía Kafka para payload '{}': {}", payload,
                    e.getMessage(), e);
        } catch (Exception e) {
            logger.error("Error en crear el usuario del chat vía Kafka para payload '{}': {}", payload, e.getMessage(),
                    e);
        }
    }

    @KafkaListener(topics = "sovschool.curso.chat.actualizar", groupId = "${spring.kafka.consumer.group-id:sovschool-back-chat-group}")
    public void onActualizarCursoChat(
            @Payload Curso curso,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key,
            @Header(name = KafkaHeaders.RECEIVED_PARTITION, required = false) Integer partition,
            @Header(name = KafkaHeaders.OFFSET, required = false) Long offset) {
        try {
            logger.info("Recibido evento actualizarChatCurso key={} partition={} offset={} cursoId={}",
                    key, partition, offset, curso != null ? curso.getIdCurso() : null);

            if (curso == null) {
                logger.error("Evento de actualización de chat recibido con payload nulo");
                return;
            }

            this.cursoChatService.actualizarCursoChat(curso);
            logger.info("Curso chat actualizado con éxito para cursoId={}", curso.getIdCurso());
        } catch (InternalServerException e) {
            logger.error("Error interno al actualizar el chat del curso {}: {}",
                    curso != null ? curso.getIdCurso() : null, e.getMessage(), e);
        } catch (Exception e) {
            logger.error("Error inesperado al actualizar el chat del curso {}: {}",
                    curso != null ? curso.getIdCurso() : null,
                    e.getCause() != null ? e.getCause().toString() : e.getMessage(), e);
        }
    }
}
