package com.sovereingschool.back_streaming.Services;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.sovereingschool.back_common.Exceptions.InternalServerException;
import com.sovereingschool.back_common.Exceptions.NotFoundException;
import com.sovereingschool.back_common.Exceptions.RepositoryException;
import com.sovereingschool.back_common.Models.Clase;
import com.sovereingschool.back_common.Models.Curso;
import com.sovereingschool.back_common.Repositories.ClaseRepository;
import com.sovereingschool.back_streaming.Repositories.UsuarioCursosRepository;

@Service
@Transactional
public class StreamingService {
    private final Map<String, Process> ffmpegProcesses = new ConcurrentHashMap<>();

    private final ClaseRepository claseRepo;
    private final UsuarioCursosRepository usuarioCursosRepository;
    private final FfmpegService ffmpegService;

    private final Logger logger = LoggerFactory.getLogger(StreamingService.class);

    private final String uploadDir;

    private final Executor executor;

    /**
     * Constructor de StreamingService
     *
     * @param uploadDir               Ruta de carga de archivos
     * @param claseRepo               Repositorio de clases
     * @param usuarioCursosRepository Repositorio de usuarios y cursos
     * @param mongoTemplate           MongoTemplate para operaciones de base de
     *                                datos
     */
    public StreamingService(
            @Value("${variable.VIDEOS_DIR}") String uploadDir,
            ClaseRepository claseRepo,
            UsuarioCursosRepository usuarioCursosRepository,
            FfmpegService ffmpegService) {
        this.uploadDir = uploadDir;
        this.claseRepo = claseRepo;
        this.usuarioCursosRepository = usuarioCursosRepository;
        this.ffmpegService = ffmpegService;
        // Cambiar si hay más de una GPU, o si se procesan todos los videos con CPU
        this.executor = Executors.newFixedThreadPool(1);
    }

    /**
     * Función para convertir los videos de un curso en paralelo.
     * 
     * @param curso Curso con los videos
     * @throws NotFoundException Si no hay clases en el curso
     */
    @Async
    public CompletableFuture<Curso> convertVideos(Curso curso) {
        if (curso.getClasesCurso() == null || curso.getClasesCurso().isEmpty()) {
            return CompletableFuture.failedFuture(new NotFoundException("Curso sin clases"));
        }

        Path baseUploadDir = Paths.get(uploadDir);
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (Clase clase : curso.getClasesCurso()) {
            Path destinationPath = baseUploadDir.resolve(curso.getIdCurso().toString())
                    .resolve(clase.getIdClase().toString());
            String direccion = clase.getDireccionClase();
            if (direccion == null ||
                    direccion.isEmpty() ||
                    direccion.contains(destinationPath.toString()) ||
                    direccion.endsWith(".m3u8") ||
                    !direccion.contains(".")) {
                continue;
            }

            CompletableFuture<Void> future = CompletableFuture.runAsync(() -> {
                String originalName = Thread.currentThread().getName();
                try {
                    Thread.currentThread().setName(originalName + "-Conv-Clase-" + clase.getIdClase());
                    processSingleClase(curso, clase, baseUploadDir, destinationPath);
                } catch (Exception e) {
                    logger.error("Error en conversión de clase {}: {}", clase.getIdClase(), e.getMessage());
                    throw new CompletionException(e);
                } finally {
                    Thread.currentThread().setName(originalName);
                }
            }, this.executor);

            futures.add(future);
        }

        CompletableFuture<Void> allOf = CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]));

        return allOf.handle((ignored, ex) -> {
            if (ex != null) {
                logger.warn("Conversión del curso {} finalizada con errores", curso.getIdCurso(), ex);
            } else {
                logger.info("Finalizado proceso paralelo para curso {}", curso.getIdCurso());
            }
            return curso;
        });
    }

    /**
     * Función para obtener la URL de la previsualización
     * 
     * @param idPreview ID de la previsualización
     * @return Path con la URL de la previsualización
     * @throws InternalServerException
     */
    public Path getPreview(String idPreview) throws InternalServerException {
        Path baseUploadDir = Paths.get(uploadDir);
        Path previewDir = baseUploadDir.resolve("previews");
        Path m3u8 = previewDir.resolve(idPreview + ".m3u8");
        while (!Files.exists(m3u8)) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InternalServerException("Error al esperar a que se genere el preview: " + e.getMessage());
            }
        }
        return m3u8;
    }

    public void registrarProgreso(Long idUsuario, Long idCurso, Long idClase, int segmentIndex) {
        // Delegar la actualización a la capa de repositorio
        usuarioCursosRepository.updateProgress(idUsuario, idCurso, idClase, segmentIndex);
    }

    /**
     * Función para iniciar la transmisión en vivo
     * 
     * @param streamId     ID del flujo
     * @param inputStream  InputStream con el flujo
     * @param videoSetting String[] con la configuración de la transmisión
     * @throws IOException
     * @throws IllegalArgumentException
     * @throws RepositoryException
     * @throws InternalServerException
     */
    public void startLiveStreamingFromStream(String streamId, Object inputStream, String[] videoSetting)
            throws IOException, IllegalArgumentException, RepositoryException,
            InternalServerException {
        Clase clase = claseRepo.findByDireccionClase(streamId).orElseThrow(
                () -> new RepositoryException("No se encuentra la clase con la dirección " + streamId));
        Long idCurso = clase.getCursoClase().getIdCurso();
        Long idClase = clase.getIdClase();
        Path baseUploadDir = Paths.get(uploadDir);
        Path outputDir = baseUploadDir.resolve(idCurso.toString()).resolve(idClase.toString());
        claseRepo.updateClase(idClase, clase.getNombreClase(), clase.getTipoClase(),
                outputDir.toString() + "/master.m3u8",
                clase.getPosicionClase());

        if (!Files.exists(outputDir)) {
            Files.createDirectories(outputDir);
        }

        List<String> ffmpegCommand;
        if (inputStream instanceof String str) {
            ffmpegCommand = this.ffmpegService.creaComandoFFmpeg(str, true, videoSetting);
        } else if (inputStream instanceof InputStream) {
            ffmpegCommand = this.ffmpegService.creaComandoFFmpeg("pipe:0", true, videoSetting);
        } else {
            logger.error("Tipo de entrada no soportado");
            return;
        }
        ProcessBuilder processBuilder = new ProcessBuilder(ffmpegCommand);

        processBuilder.directory(outputDir.toFile());
        processBuilder.redirectErrorStream(true);

        Process process = processBuilder.start();
        String processKey = streamId.substring(streamId.lastIndexOf("_") + 1);
        ffmpegProcesses.put(processKey, process);

        executor.execute(() -> {
            String originalName = Thread.currentThread().getName();
            Thread.currentThread().setName("FFmpegLog-" + processKey);

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                boolean sdpSent = false;
                while ((line = reader.readLine()) != null) {
                    System.out.println("FFmpeg clase " + clase.getIdClase() + ": " + line);
                    if (!sdpSent && inputStream instanceof InputStream sdpStream && line.contains("ffmpeg version")) {
                        sdpSent = this.sendSDP(process, sdpStream);
                    }
                }
            } catch (IOException e) {
                logger.error("Error leyendo salida de FFmpeg para el stream {}: {}", processKey, e.getMessage());
            } finally {
                Thread.currentThread().setName(originalName);
                ffmpegProcesses.remove(processKey);
            }
        });
    }

    /**
     * Función para detener el proceso FFmpeg para un usuario
     * 
     * @param streamId ID del flujo
     * @throws InternalServerException
     */
    public void stopFFmpegProcessForUser(String streamId) throws InternalServerException {
        String sessionId = streamId.substring(streamId.lastIndexOf('_') + 1);
        Process process = ffmpegProcesses.remove(sessionId);

        if (process == null)
            return;

        try {
            process.destroy();
            if (!process.waitFor(3, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InternalServerException("El proceso fue interrumpido: " + e.getMessage(), e);
        }
    }

    /**
     * Función para procesar una clase
     * 
     * @param curso         Curso con los videos
     * @param clase         Clase con los videos
     * @param baseUploadDir Path con la ruta de carga de archivos
     * @throws IOException
     * @throws InterruptedException
     * @throws InternalServerException
     */
    protected void processSingleClase(Curso curso, Clase clase, Path baseUploadDir, Path destinationPath)
            throws InternalServerException {

        Path inputPath = Paths.get(clase.getDireccionClase());
        Path targetPath;
        try {
            Files.createDirectories(destinationPath);
            targetPath = destinationPath.resolve(inputPath.getFileName());
            Files.move(inputPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            logger.error("Error en mover el video de la clase {}: {}", clase.getIdClase(), e.getMessage());
            throw new InternalServerException("Error en mover el video de la clase " + clase.getIdClase());
        }

        List<String> ffmpegCommand = this.ffmpegService
                .creaComandoFFmpeg(targetPath.toAbsolutePath().toString(), false, null);

        if (ffmpegCommand != null) {
            ProcessBuilder processBuilder = new ProcessBuilder(ffmpegCommand);
            processBuilder.directory(destinationPath.toFile());
            processBuilder.redirectErrorStream(true);
            try {
                Process process = processBuilder.start();

                try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        System.out.println("FFmpeg [Clase " + clase.getIdClase() + "]: " + line);
                    }
                } catch (IOException e) {
                    process.destroy();
                    logger.error("Error leyendo salida de FFmpeg en clase {}: {}", clase.getIdClase(), e.getMessage());
                    return;
                }

                int exitCode = process.waitFor();
                if (exitCode != 0) {
                    logger.warn("FFmpeg terminó con errores (code {}) en clase {}", exitCode, clase.getIdClase());
                    return;
                }

                clase.setDireccionClase(destinationPath.resolve("master.m3u8").toString());
                clase.setCursoClase(curso);
                clase = this.claseRepo.save(clase);
                logger.info("Clase {} convertida con éxito.", clase.getIdClase());
            } catch (IOException e) {
                logger.error("Error al convertir la clase {}: {}", clase.getIdClase(), e.getMessage());
                throw new InternalServerException("Error al convertir la clase " + clase.getIdClase());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                logger.error("Error al convertir la clase {}: {}", clase.getIdClase(), e.getMessage());
                throw new InternalServerException("Error al convertir la clase " + clase.getIdClase());
            }
        }
    }

    /**
     * Función para enviar el SDP a FFmpeg
     * 
     * @param process   Process con el proceso FFmpeg
     * @param sdpStream InputStream con el flujo de entrada
     * @return Booleano con el resultado de la operación
     * @throws IOException
     */
    protected boolean sendSDP(Process process, InputStream sdpStream) throws IOException {
        try {
            logger.info("➡️ Enviando SDP a FFmpeg...");
            OutputStream os = process.getOutputStream();
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = sdpStream.read(buffer)) != -1) {
                os.write(buffer, 0, bytesRead);
            }
            os.flush();
            os.close();
            logger.info("✅ SDP enviado y stdin cerrado");
            return true;
        } catch (IOException e) {
            logger.error("Error al enviar SDP a FFmpeg: {}", e.getMessage());
            return false;
        }
    }
}