package com.sovereingschool.back_chat.Services;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.bson.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.data.mongodb.core.ChangeStreamOptions;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.http.HttpStatusCode;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;

import com.sovereingschool.back_chat.Configurations.WebClientConfig;
import com.sovereingschool.back_chat.DTOs.ClaseChatDTO;
import com.sovereingschool.back_chat.DTOs.CursoChatDTO;
import com.sovereingschool.back_chat.DTOs.InitChatDTO;
import com.sovereingschool.back_chat.DTOs.MensajeChatDTO;
import com.sovereingschool.back_chat.Models.ClaseChat;
import com.sovereingschool.back_chat.Models.CursoChat;
import com.sovereingschool.back_chat.Models.MensajeChat;
import com.sovereingschool.back_chat.Models.UsuarioChat;
import com.sovereingschool.back_chat.Repositories.CursoChatRepository;
import com.sovereingschool.back_chat.Repositories.MensajeChatRepository;
import com.sovereingschool.back_chat.Repositories.UsuarioChatRepository;
import com.sovereingschool.back_common.Models.Clase;
import com.sovereingschool.back_common.Models.Curso;
import com.sovereingschool.back_common.Models.RoleEnum;
import com.sovereingschool.back_common.Models.Usuario;
import com.sovereingschool.back_common.Repositories.ClaseRepository;
import com.sovereingschool.back_common.Repositories.CursoRepository;
import com.sovereingschool.back_common.Repositories.UsuarioRepository;

import jakarta.persistence.EntityNotFoundException;
import jakarta.transaction.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

@Service
@Transactional
public class InitChatService {
    private final String backStreamURL;
    private final WebClientConfig webClientConfig;
    private final UsuarioChatRepository usuarioChatRepo;
    private final MensajeChatRepository mensajeChatRepo;
    private final UsuarioRepository usuarioRepo;
    private final CursoRepository cursoRepo;
    private final CursoChatRepository cursoChatRepo;
    private final ClaseRepository claseRepo;
    private final SimpMessagingTemplate simpMessagingTemplate;
    private final ReactiveMongoTemplate reactiveMongoTemplate;

    private final Logger logger = LoggerFactory.getLogger(InitChatService.class);

    private final Map<Long, Integer> progresos;

    /**
     * Constructor de InitChatService
     *
     * @param cursoChatRepo   Repositorio de cursos de chat
     * @param initAppService  Servicio de inicialización
     * @param cursoRepo       Repositorio de cursos
     * @param claseRepo       Repositorio de clases
     * @param usuarioRepo     Repositorio de usuarios
     * @param mensajeChatRepo Repositorio de mensajes de chat
     * @param usuarioChatRepo Repositorio de usuarios de chat
     * @param jwtUtil         Utilidad de JWT
     */
    public InitChatService(
            @Value("${variable.BACK_STREAM_DOCKER}") String backStreamURL,
            CursoChatRepository cursoChatRepo, ClaseRepository claseRepo,
            UsuarioChatRepository usuarioChatRepo, MensajeChatRepository mensajeChatRepo,
            UsuarioRepository usuarioRepo, CursoRepository cursoRepo, SimpMessagingTemplate simpMessagingTemplate,
            ReactiveMongoTemplate reactiveMongoTemplate,
            WebClientConfig webClientConfig) {
        this.backStreamURL = backStreamURL;
        this.cursoChatRepo = cursoChatRepo;
        this.claseRepo = claseRepo;
        this.usuarioChatRepo = usuarioChatRepo;
        this.mensajeChatRepo = mensajeChatRepo;
        this.usuarioRepo = usuarioRepo;
        this.cursoRepo = cursoRepo;
        this.simpMessagingTemplate = simpMessagingTemplate;
        this.reactiveMongoTemplate = reactiveMongoTemplate;
        this.webClientConfig = webClientConfig;
        this.progresos = new HashMap<>();
    }

    /**
     * Convierte una lista de Mensajes en una lista de MensajesDTO
     * Gestiona también la respuesta de los mensajes y las preguntas
     * 
     * @param mensajes Lista de mensajes
     * @return Lista de MensajesDTO
     */
    public List<MensajeChatDTO> getMensajesDTO(List<MensajeChat> mensajes) {
        List<MensajeChatDTO> mensajesDTO = new ArrayList<>();
        for (MensajeChat mensaje : mensajes) {
            MensajeChat respuesta = null;
            if (mensaje.getRespuesta() != null) {
                respuesta = mensajeChatRepo.findById(mensaje.getRespuesta()).orElseThrow(() -> {
                    logger.error("Error en obtener la respuesta del mensaje");
                    throw new EntityNotFoundException("Error en obtener la respuesta del mensaje");
                });
            }
            MensajeChatDTO respuestaDTO = null;
            if (respuesta != null) {
                String nombreUsuario = this.usuarioRepo.findNombreUsuarioForId(respuesta.getIdUsuario())
                        .orElseThrow(() -> {
                            logger.error("Error en obtener el nombre del usuario");
                            throw new EntityNotFoundException("Error en obtener el nombre del usuario");
                        });
                respuestaDTO = new MensajeChatDTO(
                        respuesta.getId(), // String id_mensaje
                        respuesta.getIdCurso(), // Long id_curso
                        respuesta.getIdClase(), // Long id_clase
                        respuesta.getIdUsuario(), // Long id_usuario
                        null, // String nombre_curso
                        null, // String nombre_clase
                        nombreUsuario, // String nombre_usuario
                        this.getRangoUsuario(respuesta.getIdUsuario(), respuesta.getIdCurso()), // Int rango usuario
                        null, // String foto_curso
                        this.usuarioRepo.findFotosUsuarioForId(respuesta.getIdUsuario()).get(0).split(",")[0], // String
                        // foto_usuario
                        null, // MensajeChatDTO respuesta
                        respuesta.getMomento(), // int momento
                        respuesta.getMensaje(), // String mensaje
                        respuesta.getFecha()); // Date fecha
            }

            String nombreUsuario = this.usuarioRepo.findNombreUsuarioForId(mensaje.getIdUsuario())
                    .orElseThrow(() -> {
                        logger.error("Error en obtener el nombre del usuario");
                        throw new EntityNotFoundException("Error en obtener el nombre del usuario");
                    });

            Curso curso = cursoRepo.findById(mensaje.getIdCurso()).orElseThrow(() -> {
                logger.error("InitChatService: getMensajeDTO: Error en obtener el curso con ID {}",
                        mensaje.getIdCurso());
                throw new EntityNotFoundException("Error en obtener el curso con ID " + mensaje.getIdCurso());
            });

            String nombreCurso = curso.getNombreCurso();
            String imagenCurso = curso.getImagenCurso();
            String nombreClase = curso.getClasesCurso().stream()
                    .filter(Objects::nonNull)
                    .filter(clase -> clase.getIdClase().equals(mensaje.getIdClase()))
                    .map(Clase::getNombreClase)
                    .findFirst()
                    .orElse(null);

            MensajeChatDTO mensajeDTO = new MensajeChatDTO(
                    mensaje.getId(), // String id_mensaje
                    mensaje.getIdCurso(), // Long id_curso
                    mensaje.getIdClase(), // Long id_clase
                    mensaje.getIdUsuario(), // Long id_usuario
                    nombreCurso, // String nombre_curso
                    nombreClase, // String nombre_clase
                    nombreUsuario, // String nombre_usuario
                    this.getRangoUsuario(mensaje.getIdUsuario(), mensaje.getIdCurso()), // Integer rango usuario
                    imagenCurso, // String foto_curso
                    usuarioRepo.findFotosUsuarioForId(mensaje.getIdUsuario()).get(0).split(",")[0], // String
                                                                                                    // foto_usuario
                    respuestaDTO, // MensajeChatDTO respuesta
                    mensaje.getMomento(), // int momento
                    mensaje.getMensaje(), // String mensaje
                    mensaje.getFecha()); // Date fecha
            mensajesDTO.add(mensajeDTO);
        }
        return mensajesDTO;
    }

    /**
     * Función para inicializar el chat de un usuario
     *
     * @param idUsuario el id del usuario
     * @return InitChatDTO con los los chats del usuario
     * @throws IllegalArgumentException si el idUsuario es nulo
     * @throws EntityNotFoundException  si el usuario no existe
     */
    public InitChatDTO initChat(Long idUsuario) {
        // Validar que el ID no sea nulo
        if (idUsuario == null) {
            throw new IllegalArgumentException("El ID de usuario no puede ser nulo");
        }
        UsuarioChat usuarioChat = this.usuarioChatRepo.findByIdUsuario(idUsuario).orElseThrow(() -> {
            logger.error("Error en obtener el usuario chat: no se encuentra el documento");
            throw new EntityNotFoundException("Error en obtener el usuario chat: no se encuentra el documento");
        });

        // Obtiene los mensajes del usuario
        List<MensajeChatDTO> mensajesDTO = this.getMessageUser(usuarioChat);

        // Obtiene los cursos del usuario
        List<CursoChatDTO> cursosChatDTO = this.getCursosUser(usuarioChat);

        this.progresos.clear();
        return new InitChatDTO(usuarioChat.getIdUsuario(), mensajesDTO, cursosChatDTO);
    }

    /**
     * Función para obtener las clases del chat de un usuario
     * 
     * @param clasesDocs Lista de Documentos de MongoDB
     * @return Lista de ClaseChatDTO
     */
    protected List<ClaseChatDTO> fetchClasesChat(List<Document> clasesDocs) {
        if (clasesDocs == null || clasesDocs.isEmpty())
            return new ArrayList<>();

        return clasesDocs.stream().map(doc -> {
            Long idClase = doc.getLong("idClase");
            Long idCurso = doc.getLong("idCurso");

            // Obtener mensajes de la clase
            List<MensajeChatDTO> mensajesClaseDTO = fetchMensajesFromIds(doc.getList("mensajes", String.class));

            // Obtener nombre de la clase
            String nombreClase = claseRepo.findNombreClaseById(idClase).orElseThrow(() -> {
                logger.error("Error en obtener el nombre de la clase {} en notifyCourseChat", idClase);
                throw new EntityNotFoundException("Error en obtener el nombre de la clase");
            });

            return new ClaseChatDTO(idClase, idCurso, nombreClase, mensajesClaseDTO);
        }).toList();
    }

    /**
     * Función para obtener los cursos del usuario
     * 
     * @param cursosMongoIds Lista de IDs de cursos
     * @return Lista de CursoChatDTO
     */
    protected List<CursoChatDTO> fetchCursosUsuario(List<String> cursosMongoIds) {
        if (cursosMongoIds == null || cursosMongoIds.isEmpty())
            return new ArrayList<>();

        // Traemos todos los documentos de CursoChat de una sola vez
        List<CursoChat> cursosChat = cursoChatRepo.findAllById(cursosMongoIds);

        return cursosChat.stream().map(cursoChat -> {
            Long idCurso = cursoChat.getIdCurso();

            // Reutilizamos la lógica de procesar clases que definimos antes
            List<ClaseChatDTO> clasesDTO = mapClasesToDTO(cursoChat.getClases());

            // Datos del curso principal
            Curso curso = cursoRepo.findById(idCurso).orElseThrow(() -> {
                logger.error("InitChatService: notifyUsersChat: Error en obtener el curso con ID {}", idCurso);
                throw new EntityNotFoundException("Error en obtener el curso con ID " + idCurso);
            });

            return new CursoChatDTO(
                    idCurso,
                    clasesDTO,
                    new ArrayList<>(), // Aquí podrías pasar mensajes específicos si el DTO lo requiere
                    curso.getNombreCurso(),
                    curso.getImagenCurso());
        }).toList();
    }

    /**
     * Función para obtener los mensajes de un listado de IDs
     *
     * @param ids Lista de IDs
     * @return Lista de MensajeChatDTO
     */
    protected List<MensajeChatDTO> fetchMensajesFromIds(List<String> ids) {
        if (ids == null || ids.isEmpty())
            return new ArrayList<>();
        List<MensajeChat> mensajes = mensajeChatRepo.findAllById(ids);
        return (mensajes.isEmpty()) ? new ArrayList<>() : getMensajesDTO(mensajes);

    }

    /**
     * Función para generar un mensaje vacío
     * 
     * @param cursoChat CursoChat del curso
     * @param curso     Curso del curso
     * @return MensajeChatDTO con los datos del mensaje
     */
    protected MensajeChatDTO generateNoMessage(CursoChat cursoChat, Curso curso) {
        return new MensajeChatDTO(
                null, // idMensaje
                cursoChat.getIdCurso(), // idCurso
                null, // idClase
                null, // idUsuario
                curso.getNombreCurso(), // nombreCurso
                null, // nombreClase
                null, // nombreUsuario
                null, // Integer rango usuario
                curso.getImagenCurso(), // fotoCurso
                null, // fotoUsuario
                null, // respuesta
                null, // pregunta
                "No hay mensajes en este curso", // mensaje
                null // fecha
        );
    }

    /**
     * Función para obtener los cursos del usuario
     * 
     * @param usuarioChat UsuarioChat del usuario
     * @return Lista de CursoChatDTO
     */
    protected List<CursoChatDTO> getCursosUser(UsuarioChat usuarioChat) {
        List<CursoChatDTO> cursosChatDTO = new ArrayList<>();
        if (usuarioChat.getCursos() != null && !usuarioChat.getCursos().isEmpty()) {
            List<CursoChat> cursosChat = this.cursoChatRepo.findAllById(usuarioChat.getCursos());
            if (!cursosChat.isEmpty()) {
                for (CursoChat cursoChat : cursosChat) {
                    Curso curso = cursoRepo.findById(cursoChat.getIdCurso()).orElseThrow(() -> {
                        logger.error("InitChatService: initChat: Error en obtener el curso con ID {}",
                                cursoChat.getIdCurso());
                        throw new EntityNotFoundException("Error en obtener el curso con ID " + cursoChat.getIdCurso());
                    });

                    List<MensajeChatDTO> mensajes;
                    if (cursoChat.getUltimo() != null) {
                        mensajes = this.mensajeChatRepo.findById(cursoChat.getUltimo())
                                .map(ultimo -> this.getMensajesDTO(List.of(ultimo)))
                                .orElseGet(() -> List.of(this.generateNoMessage(cursoChat, curso)));
                    } else {
                        mensajes = List.of(this.generateNoMessage(cursoChat, curso));
                    }

                    // Suponiendo que no tienes clases todavía
                    List<ClaseChatDTO> clases = new ArrayList<>();

                    // Crear record directamente
                    CursoChatDTO cursoChatDTO = new CursoChatDTO(
                            cursoChat.getIdCurso(),
                            clases,
                            mensajes,
                            curso.getNombreCurso(),
                            curso.getImagenCurso());

                    cursosChatDTO.add(cursoChatDTO);
                }

            }
        }
        return cursosChatDTO;
    }

    /**
     * Función para obtener los mensajes del usuario
     * 
     * @param usuarioChat UsuarioChat del usuario
     * @return Lista de MensajeChatDTO
     */
    protected List<MensajeChatDTO> getMessageUser(UsuarioChat usuarioChat) {
        List<MensajeChatDTO> mensajesDTO = new ArrayList<>();
        if (usuarioChat.getMensajes() != null && !usuarioChat.getMensajes().isEmpty()) {
            List<MensajeChat> mensajes = this.mensajeChatRepo.findAllById(usuarioChat.getMensajes());
            if (!mensajes.isEmpty()) {
                mensajesDTO = getMensajesDTO(mensajes);
            }
        }
        return mensajesDTO;
    }

    /**
     * Función para convertir una lista de ClaseChat en una lista de ClaseChatDTO
     * 
     * @param clasesChat Lista de ClaseChat
     * @return Lista de ClaseChatDTO
     */
    protected List<ClaseChatDTO> mapClasesToDTO(List<ClaseChat> clasesChat) {
        if (clasesChat == null || clasesChat.isEmpty())
            return new ArrayList<>();

        return clasesChat.stream().map(claseChat -> {
            List<MensajeChatDTO> mensajesClaseDTO = fetchMensajesFromIds(claseChat.getMensajes());

            String nombreClase = claseRepo.findNombreClaseById(claseChat.getIdClase()).orElseThrow(() -> {
                logger.error("Error en obtener el nombre de la clase {}", claseChat.getIdClase());
                throw new EntityNotFoundException("Error en obtener el nombre de la clase");
            });

            return new ClaseChatDTO(
                    claseChat.getIdClase(),
                    claseChat.getIdCurso(),
                    nombreClase,
                    mensajesClaseDTO);
        }).toList();
    }

    /**
     * Función que notifica los cambios en el chat de un curso
     * 
     * @param document Documento que contiene los cambios
     *                 El documento tiene que ser de tipo CursoChat
     */
    protected void notifyCoursesChat(Document document) {
        Long idCurso = document.getLong("idCurso");

        // 1. Obtener datos básicos del curso
        Curso curso = cursoRepo.findById(idCurso).orElseThrow(() -> {
            logger.error("InitChatService: notifyCoursesChat: Error en obtener el curso con ID {}", idCurso);
            throw new EntityNotFoundException("Error en obtener el curso con ID " + idCurso);
        });

        // 2. Procesar mensajes generales del curso
        List<MensajeChatDTO> mensajesDTO = fetchMensajesFromIds(document.getList("mensajes", String.class));

        // 3. Procesar las clases del curso
        List<ClaseChatDTO> clases = fetchClasesChat(document.getList("clases", Document.class));

        // 4. Construir y Enviar
        CursoChatDTO cursoChatDTO = new CursoChatDTO(
                idCurso, clases, mensajesDTO, curso.getNombreCurso(), curso.getImagenCurso());

        simpMessagingTemplate.convertAndSend("/init_chat/" + idCurso, cursoChatDTO);
    }

    /**
     * Función para notificar a los usuarios del chat que se ha añadido un nuevo
     * mensaje
     * 
     * @param document Document: documento de MongoDB con los datos del mensaje
     */
    protected void notifyUsersChat(Document document) {
        Long idUsuario = document.getLong("idUsuario");

        // 1. Obtener mensajes directos del usuario (Optimizado con findAllById)
        List<String> mensajesId = document.getList("mensajes", String.class);
        List<MensajeChatDTO> mensajesDTO = fetchMensajesFromIds(mensajesId);

        // 2. Obtener y procesar los cursos del usuario
        List<String> cursosMongoIds = document.getList("cursos", String.class);
        List<CursoChatDTO> cursosDTO = fetchCursosUsuario(cursosMongoIds);

        // 3. Notificar vía WebSocket
        InitChatDTO updateDTO = new InitChatDTO(idUsuario, mensajesDTO, cursosDTO);
        System.out.println("LOG: " + idUsuario);
        String destination = "/init_chat/result";
        simpMessagingTemplate.convertAndSendToUser(
                idUsuario.toString(),
                destination,
                updateDTO);
    }

    /**
     * Función para observar los cambios en las colecciones de MongoDB
     */
    @EventListener(ApplicationReadyEvent.class)
    protected void observeMultipleCollections() {
        ChangeStreamOptions options = ChangeStreamOptions.builder().build();

        Flux<Document> userChatFlux = reactiveMongoTemplate
                .changeStream("users_chat", options, Document.class)
                .map(event -> {
                    Document doc = event.getBody();
                    if (doc == null) {
                        logger.error("[users_chat] Documento nulo detectado");
                        return new Document();
                    }
                    return doc;
                })
                .doOnError(err -> logger.error("[users_chat] Error en el flux: {}", err.getMessage()))
                .retryWhen(Retry.backoff(10, Duration.ofSeconds(5))
                        .onRetryExhaustedThrow((retryBackoffSpec, retrySignal) -> retrySignal.failure()));

        userChatFlux.subscribe(doc -> {
            try {
                notifyUsersChat(doc);
            } catch (Exception e) {
                logger.error("[users_chat] Error al procesar documento: {}", e.getMessage());
            }
        });

        Flux<Document> coursesChatFlux = reactiveMongoTemplate
                .changeStream("courses_chat", options, Document.class)
                .map(event -> {
                    Document doc = event.getBody();
                    if (doc == null) {
                        logger.error("[courses_chat] Documento nulo detectado");
                        return new Document();
                    }
                    return doc;
                })
                .doOnError(err -> logger.error("[courses_chat] Error en el flux: {}", err.getMessage()))
                .retryWhen(Retry.backoff(10, Duration.ofSeconds(5))
                        .onRetryExhaustedThrow((retryBackoffSpec, retrySignal) -> retrySignal.failure()));

        coursesChatFlux.subscribe(doc -> {
            try {
                notifyCoursesChat(doc);
            } catch (Exception e) {
                logger.error("[courses_chat] Error al procesar documento: {}", e.getMessage());
            }
        });
    }

    private Integer getRangoUsuario(Long idUsuario, Long idCurso) {
        Usuario usuario = this.usuarioRepo.findById(idUsuario).orElse(null);
        if (usuario == null) {
            return 0;
        }

        if (!RoleEnum.USER.equals(usuario.getRollUsuario())) {
            return -1;
        }

        if (!this.progresos.containsKey(idUsuario)) {
            Map<Long, Integer> progresosNew = obtenerProgresosCursoHttp(idCurso, List.of(idUsuario));
            this.progresos.putAll(progresosNew);
        }
        Integer progreso = this.progresos.get(idUsuario);
        return progreso != null ? progreso : 0;
    }

    private Map<Long, Integer> obtenerProgresosCursoHttp(Long idCurso, List<Long> idsUsuarios) {
        if (idsUsuarios == null || idsUsuarios.isEmpty()) {
            return Map.of();
        }

        try {
            WebClient webClient = webClientConfig.createSecureWebClient(backStreamURL);

            Map<String, Integer> rawResponse = webClient.get()
                    .uri(uriBuilder -> uriBuilder
                            .path("/status/{idCurso}")
                            .queryParam("idsUsuarios", idsUsuarios.toArray())
                            .build(idCurso))
                    .retrieve()
                    .onStatus(
                            HttpStatusCode::isError,
                            response -> response.bodyToMono(String.class).flatMap(errorBody -> {
                                logger.error("Error HTTP al consultar progreso del curso {}: {}", idCurso, errorBody);
                                return Mono.error(new RuntimeException("Error del microservicio: " + errorBody));
                            }))
                    .bodyToMono(new ParameterizedTypeReference<Map<String, Integer>>() {
                    })
                    .onErrorResume(e -> {
                        logger.error("Error al conectar con el microservicio para curso {}: {}", idCurso,
                                e.getMessage());
                        return Mono.just(Map.of());
                    })
                    .block(Duration.ofSeconds(5));

            if (rawResponse == null || rawResponse.isEmpty()) {
                return Map.of();
            }

            Map<Long, Integer> resultado = new HashMap<>();
            for (Map.Entry<String, Integer> entry : rawResponse.entrySet()) {
                try {
                    resultado.put(Long.valueOf(entry.getKey()), entry.getValue());
                } catch (NumberFormatException ignored) {
                    logger.warn("Clave no numérica en respuesta de progreso: {}", entry.getKey());
                }
            }
            return resultado;
        } catch (Exception e) {
            logger.error("Error inesperado obteniendo progreso por HTTP: {}", e.getMessage());
            return Map.of();
        }
    }

}