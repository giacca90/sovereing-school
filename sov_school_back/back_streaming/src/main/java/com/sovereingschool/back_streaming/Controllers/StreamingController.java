package com.sovereingschool.back_streaming.Controllers;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.sovereingschool.back_common.Exceptions.InternalServerException;
import com.sovereingschool.back_common.Models.Clase;
import com.sovereingschool.back_common.Models.Curso;
import com.sovereingschool.back_common.Models.Usuario;
import com.sovereingschool.back_streaming.Repositories.UsuarioCursosRepository;
import com.sovereingschool.back_streaming.Services.StreamingService;
import com.sovereingschool.back_streaming.Services.UsuarioCursosService;

@RestController
public class StreamingController {

    private static class LimitedInputStream extends java.io.InputStream {
        private final RandomAccessFile file;
        private long remaining;

        public LimitedInputStream(RandomAccessFile file, long remaining) {
            this.file = file;
            this.remaining = remaining;
        }

        @Override
        public void close() throws IOException {
            file.close();
            super.close();
        }

        @Override
        public int read() throws IOException {
            if (remaining > 0) {
                remaining--;
                return file.read();
            } else {
                return -1;
            }
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (remaining <= 0) {
                return -1;
            }
            int toRead = (int) Math.min(len, remaining);
            int read = file.read(b, off, toRead);
            if (read != -1) {
                remaining -= read;
            }
            return read;
        }

    }

    private final UsuarioCursosService usuarioCursosService;
    private final StreamingService streamingService;
    private final UsuarioCursosRepository usuarioCursosRepository;

    private final Logger logger = LoggerFactory.getLogger(StreamingController.class);

    /**
     * Constructor de StreamingController
     *
     * @param usuarioCursosService    Servicio de usuarios de cursos
     * @param streamingService        Servicio de streaming
     * @param usuarioCursosRepository Repositorio de cursos de usuario
     */
    public StreamingController(UsuarioCursosService usuarioCursosService,
            StreamingService streamingService,
            UsuarioCursosRepository usuarioCursosRepository) {
        this.usuarioCursosService = usuarioCursosService;
        this.streamingService = streamingService;
        this.usuarioCursosRepository = usuarioCursosRepository;
    }

    /**
     * Función para actualizar el streaming del curso
     * 
     * @param curso Curso a actualizar
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @PostMapping("/actualizar_curso_stream")
    public ResponseEntity<?> actualizarCursoStream(@RequestBody Curso curso) {
        try {
            this.usuarioCursosService.actualizarCursoStream(curso);
            return new ResponseEntity<>("Curso stream actualizado con éxito!!!", HttpStatus.OK);
        } catch (RuntimeException e) {
            return new ResponseEntity<>(e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        } catch (Exception e) {
            return new ResponseEntity<>("Error en actualizar el stream del curso: " + e.getCause(),
                    HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para añadir una clase al curso
     * 
     * @param idCurso ID del curso
     * @param clase   Clase a añadir
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @PutMapping("/addClase/{idCurso}")
    public ResponseEntity<?> add(@PathVariable Long idCurso, @RequestBody Clase clase) {
        try {
            if (this.usuarioCursosService.addClase(idCurso, clase)) {
                return new ResponseEntity<>(true, HttpStatus.OK);
            } else {
                return new ResponseEntity<>(false, HttpStatus.OK);
            }
        } catch (Exception e) {
            String message = (e.getCause() != null) ? e.getCause().toString() : e.getMessage();
            return new ResponseEntity<>(message, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para convertir los videos de un curso
     * 
     * @param curso Curso a convertir
     * @return ResponseEntity<String> con el resultado de la operación
     * 
     */
    @PostMapping("/convertir_videos")
    public ResponseEntity<?> convertirVideos(@RequestBody Curso curso) {
        try {
            streamingService.convertVideos(curso);
            // ResponseEntity
            return new ResponseEntity<>("Videos convertidos con éxito!!!", HttpStatus.OK);
        } catch (Exception e) {
            return new ResponseEntity<>(e.getCause().toString(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para añadir un usuario
     * 
     * @param usuario Usuario a añadir
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @PutMapping("/nuevoUsuario")
    public ResponseEntity<?> create(@RequestBody Usuario usuario) {
        try {
            return new ResponseEntity<>(this.usuarioCursosService.addNuevoUsuario(usuario), HttpStatus.OK);
        } catch (Exception e) {
            return new ResponseEntity<>(e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para eliminar el curso
     * 
     * @param id ID del curso
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @DeleteMapping("/deleteCurso/{id}")
    public ResponseEntity<?> deleteCurso(@PathVariable Long id) {
        try {
            return new ResponseEntity<>(this.usuarioCursosService.deleteCurso(id), HttpStatus.OK);
        } catch (Exception e) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para eliminar el curso del usuario
     * 
     * @param id ID del usuario
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @DeleteMapping("/deleteUsuarioStream/{id}")
    public ResponseEntity<?> deleteUsuarioCursos(@PathVariable Long id) {
        try {
            return new ResponseEntity<>(this.usuarioCursosService.deleteUsuarioCursos(id), HttpStatus.OK);
        } catch (Exception e) {
            String message = (e.getCause() != null) ? e.getCause().toString() : e.getMessage();
            return new ResponseEntity<>(message, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para rellenar la base de datos
     * 
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @GetMapping("/init")
    public ResponseEntity<?> get() {
        try {
            this.usuarioCursosService.syncUserCourses();
            return new ResponseEntity<>("Iniciado stream con exito!!!", HttpStatus.OK);
        } catch (Exception e) {
            return new ResponseEntity<>(e.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para obtener las listas de un curso
     * 
     * @param idCurso ID del curso
     * @param idClase ID de la clase
     * @param lista   String con la lista a obtener
     * @param headers HttpHeaders con las cabeceras del request
     * @return ResponseEntity<String> con el resultado de la operación
     * @throws IOException
     * @throws InternalServerException
     */
    @GetMapping("/{idCurso}/{idClase}/{lista}")
    public ResponseEntity<?> getListas(@PathVariable Long idCurso,
            @PathVariable Long idClase,
            @PathVariable String lista,
            @RequestHeader HttpHeaders headers) throws IOException, InternalServerException {

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated()) {
            return new ResponseEntity<>("Error en el token de acceso", HttpStatus.UNAUTHORIZED);
        }
        Long idUsuario = (Long) authentication.getDetails();
        try {
            String direccionCarpeta = this.usuarioCursosService.getClase(idUsuario, idCurso, idClase);

            if (direccionCarpeta == null) {
                logger.error("No se encuentra la carpeta del curso: {}", direccionCarpeta);
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("No se encuentra la carpeta del curso: " + direccionCarpeta);
            }

            Path pathClase = Paths.get(direccionCarpeta);
            Path carpetaPath = pathClase.getParent();

            if (carpetaPath == null) {
                logger.error("El video no tiene ruta padre");
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("El video no tiene ruta");
            }

            Path videoPath = carpetaPath.resolve(lista);

            if (!Files.exists(videoPath)) {
                logger.error("No existe el archivo: {}", videoPath);
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body("No existe el archivo: " + videoPath);
            }

            // Obtener el tipo MIME del video
            String contentType = Files.probeContentType(videoPath);

            // Configurar las cabeceras de la respuesta
            HttpHeaders responseHeaders = this.createHeaders(contentType);

            long fileLength = Files.size(videoPath);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .contentLength(fileLength)
                    .headers(responseHeaders)
                    .body(new InputStreamResource(Files.newInputStream(videoPath)));

        } catch (Exception e) {
            logger.error("Error al obtener el video: {}", e.getMessage());
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Error al obtener el video: " + e.getMessage());
        }
    }

    /**
     * Función para obtener la lista de la previsualización
     * 
     * @param idPreview String con el ID de la previsualización
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @GetMapping("/getPreview/{idPreview}")
    public ResponseEntity<?> getPreviewList(@PathVariable String idPreview) {
        try {
            Path previewPath = this.streamingService.getPreview(idPreview);
            if (previewPath == null || !Files.exists(previewPath)) {
                return new ResponseEntity<>(HttpStatus.NOT_FOUND);
            }

            // Obtener el tipo MIME del video
            String contentType = Files.probeContentType(previewPath);

            // Configurar las cabeceras de la respuesta
            HttpHeaders responseHeaders = this.createHeaders(contentType);

            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .headers(responseHeaders)
                    .body(new InputStreamResource(Files.newInputStream(previewPath)));
        } catch (Exception e) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para obtener las partes de la previsualización
     * 
     * @param idPreview String con el ID de la previsualización
     * @param part      String con el nombre de la parte
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @GetMapping("/getPreview/{idPreview}/{part}")
    public ResponseEntity<?> getPreviewParts(@PathVariable String idPreview, @PathVariable String part) {
        try {
            Path previewPath = this.streamingService.getPreview(idPreview);
            if (previewPath == null || !Files.exists(previewPath)) {
                return new ResponseEntity<>(HttpStatus.NOT_FOUND);
            }

            Path partPath = previewPath.getParent().resolve(idPreview).resolve(part);
            // Obtener el tipo MIME del video
            String contentType = Files.probeContentType(partPath);

            // Configurar las cabeceras de la respuesta
            HttpHeaders responseHeaders = this.createHeaders(contentType);
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .headers(responseHeaders)
                    .body(new InputStreamResource(Files.newInputStream(partPath)));
        } catch (Exception e) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para obtener el progreso de una clase
     * 
     * @param idCurso ID del curso
     * @param idClase ID de la clase
     * @return ResponseEntity<?> con el progreso de la clase
     */
    @GetMapping("/progreso/{idCurso}/{idClase}")
    public ResponseEntity<?> getProgresoClase(@PathVariable Long idCurso, @PathVariable Long idClase) {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !authentication.isAuthenticated()) {
                return new ResponseEntity<>("Error en el token: no autenticado", HttpStatus.UNAUTHORIZED);
            }
            Long idUsuario = (Long) authentication.getDetails();

            // Obtener el documento del usuario
            var usuarioCursos = usuarioCursosRepository.findByIdUsuario(idUsuario)
                    .orElseThrow(() -> new RuntimeException("Usuario no encontrado"));

            // Buscar el curso y la clase
            double progreso = usuarioCursos.getCursos().stream()
                    .filter(c -> c.getIdCurso().equals(idCurso))
                    .flatMap(c -> c.getClases().stream())
                    .filter(cl -> cl.getIdClase().equals(idClase))
                    .map(cl -> {
                        if (cl.getTotalSegments() == 0)
                            return 0.0;
                        return ((double) cl.getProgress().size() / cl.getTotalSegments()) * 100;
                    })
                    .findFirst()
                    .orElse(0.0);

            return ResponseEntity.ok(progreso);
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al calcular progreso: " + e.getMessage());
        }
    }

    /**
     * Función para obtener el estado del curso
     * 
     * @param idCurso ID del curso
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @GetMapping("/status/{idCurso}")
    public ResponseEntity<?> getStatus(@PathVariable Long idCurso) {
        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !authentication.isAuthenticated()) {
                return new ResponseEntity<>("Error en el token: no autenticado", HttpStatus.UNAUTHORIZED);
            }
            Long idUsuario = (Long) authentication.getDetails();
            return new ResponseEntity<>(this.usuarioCursosService.getStatus(idUsuario, idCurso), HttpStatus.OK);
        } catch (Exception e) {
            return new ResponseEntity<>("Error en obtener la clase: " + e.getCause(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    // Endpoint interno
    @GetMapping(value = "/status/{idCurso}", params = "idsUsuarios")
    public ResponseEntity<?> getStatusBatch(
            @PathVariable Long idCurso,
            @RequestParam(required = false) Long[] idsUsuarios) {
        try {

            if (idsUsuarios.length == 0) {
                return new ResponseEntity<>(List.of(), HttpStatus.OK);
            }
            Map<Long, Integer> response = new HashMap<>();
            for (Long idUsuario : idsUsuarios) {
                double progreso = this.usuarioCursosService
                        .getStatus(idUsuario, idCurso)
                        .statusCurso()
                        .getProgressPercentage();

                int progresoEntero = (int) Math.round(progreso); // o (int) progreso para truncar
                response.put(idUsuario, progresoEntero);
            }

            return new ResponseEntity<>(response, HttpStatus.OK);
        } catch (Exception e) {
            return new ResponseEntity<>(
                    "Error en obtener el estado de los usuarios: " + e.getCause(),
                    HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para registrar un fragmento de video
     * 
     * @param idCurso ID del curso
     * @param idClase ID de la clase
     * @param segment Segmento de video
     * @return ResponseEntity<?> con el resultado de la operación
     */
    @PostMapping("/registrar-fragmento")
    public ResponseEntity<?> pingFragmento(
            @RequestParam Long idCurso,
            @RequestParam Long idClase,
            @RequestParam int segment) {

        try {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication == null || !authentication.isAuthenticated()) {
                return new ResponseEntity<>("Error en el token de acceso", HttpStatus.UNAUTHORIZED);
            }
            Long idUsuario = (Long) authentication.getDetails();
            this.streamingService.registrarProgreso(idUsuario, idCurso, idClase, segment);
            return ResponseEntity.ok().build();
        } catch (Exception e) {
            return ResponseEntity.status(500).body("Error al registrar: " + e.getMessage());
        }
    }

    /**
     * Función para obtener el video de una lista
     * 
     * @param idCurso ID del curso
     * @param idClase ID de la clase
     * @param lista   String con la lista a obtener
     * @param video   String con el nombre del video
     * @param headers HttpHeaders con las cabeceras del request
     * @return ResponseEntity<InputStreamResource> con el resultado de la operación
     * @throws IOException
     * @throws InternalServerException
     */
    @GetMapping("/{idCurso}/{idClase}/{lista}/{video}")
    public ResponseEntity<InputStreamResource> streamVideo(@PathVariable Long idCurso,
            @PathVariable Long idClase,
            @PathVariable String lista,
            @PathVariable String video,
            @RequestHeader HttpHeaders headers) throws IOException, InternalServerException {

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated()
                || "anonymousUser".equals(authentication.getPrincipal())) {
            return new ResponseEntity<>(HttpStatus.UNAUTHORIZED);
        }
        Long idUsuario = (Long) authentication.getDetails();
        String direccionCarpeta = this.usuarioCursosService.getClase(idUsuario, idCurso, idClase);
        direccionCarpeta = direccionCarpeta.substring(0, direccionCarpeta.lastIndexOf("/"));
        if (direccionCarpeta == null) {
            logger.error("El video no tiene ruta");
            return ResponseEntity.notFound().build();
        }

        Path carpetaPath = Paths.get(direccionCarpeta);

        Path videoPath = carpetaPath.resolve(lista);

        videoPath = videoPath.resolve(video);

        if (!Files.exists(videoPath)) {
            logger.error("!No existe el archivo: {}", videoPath);
            return ResponseEntity.notFound().build();
        }

        // Obtener el tipo MIME del video
        String contentType = Files.probeContentType(videoPath);

        // Configurar las cabeceras de la respuesta
        HttpHeaders responseHeaders = this.createHeaders(contentType);

        Long fileLength = Files.size(videoPath);
        List<HttpRange> ranges = headers.getRange();
        if (ranges.isEmpty()) {
            return ResponseEntity.ok()
                    .contentType(MediaType.APPLICATION_OCTET_STREAM)
                    .contentLength(fileLength)
                    .headers(responseHeaders)
                    .body(new InputStreamResource(Files.newInputStream(videoPath)));
        }

        HttpRange range = ranges.get(0);
        long start = range.getRangeStart(0);
        long end = range.getRangeEnd(fileLength);
        if (end > fileLength - 1) {
            end = fileLength - 1;
        }
        long rangeLength = end - start + 1;

        try (RandomAccessFile file = new RandomAccessFile(videoPath.toFile(), "r")) {
            file.seek(start);

            InputStreamResource resource = new InputStreamResource(new LimitedInputStream(file, rangeLength));

            return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_OCTET_STREAM_VALUE)
                    .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(rangeLength))
                    .header(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + fileLength)
                    .headers(responseHeaders)
                    .body(resource);
        }
    }

    /**
     * Función para eliminar una clase del curso
     * 
     * @param idCurso ID del curso
     * @param idClase ID de la clase
     * @return ResponseEntity<String> con el resultado de la operación
     */
    @DeleteMapping("/deleteClase/{idCurso}/{idClase}")
    public ResponseEntity<?> update(@PathVariable Long idCurso, @PathVariable Long idClase) {
        try {
            if (this.usuarioCursosService.deleteClase(idCurso, idClase)) {
                return new ResponseEntity<>(true, HttpStatus.OK);
            } else {
                return new ResponseEntity<>(false, HttpStatus.OK);
            }
        } catch (Exception e) {
            String message = (e.getCause() != null) ? e.getCause().toString() : e.getMessage();
            return new ResponseEntity<>(message, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Función para crear las cabeceras de la respuesta
     * 
     * @param contentType String con el tipo de contenido
     * @return HttpHeaders con las cabeceras de la respuesta
     */
    protected HttpHeaders createHeaders(String contentType) {
        HttpHeaders responseHeaders = new HttpHeaders();
        responseHeaders.setContentType(MediaType.parseMediaType(contentType));
        responseHeaders.add(HttpHeaders.CONTENT_DISPOSITION, "inline");
        responseHeaders.add(HttpHeaders.CACHE_CONTROL, "no-store");
        responseHeaders.add(HttpHeaders.ACCESS_CONTROL_EXPOSE_HEADERS, HttpHeaders.CONTENT_DISPOSITION);
        return responseHeaders;
    }
}
