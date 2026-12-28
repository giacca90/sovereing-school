package com.sovereingschool.back_streaming.Services;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.sovereingschool.back_common.Exceptions.InternalServerException;
import com.sovereingschool.back_streaming.Models.ResolutionProfile;
import com.sovereingschool.back_streaming.Utils.GPUDetector;

import org.springframework.stereotype.Service;

@Service
public class FfmpegService {
    private static final String FFMPEG_MAP = "-map";

    private static final String FFMPEG_CODEC_VIDEO = "-c:v:";
    private static final String FFMPEG_PROFILE_VIDEO = "-profile:v:";
    private static final String FFMPEG_LEVEL_VIDEO = "-level:v:";
    private static final String FFMPEG_BITRATE_VIDEO = "-b:v:";
    private static final String FFMPEG_MAXRATE_VIDEO = "-maxrate:v:";
    private static final String FFMPEG_BUFSIZE_VIDEO = "-bufsize:v:";
    private static final String FFMPEG_GOP = "-g";
    private static final String FFMPEG_KEYINT_MIN = "-keyint_min";
    private static final String CODEC_LIBX264 = "libx264";
    private static final String FFMPEG_PIPE = "pipe:";
    private static final String FFMPEG_MAP_AUDIO_STREAM_0 = "0:a:0?";
    private static final String FFMPEG_CODEC_AUDIO = "-c:a:";
    private static final String FFMPEG_BITRATE_AUDIO = "-b:a:";

    private final Logger logger = LoggerFactory.getLogger(FfmpegService.class);

    /**
     * Función para aplicar la aceleración de hardware
     * 
     * @param command List<String> con el comando FFmpeg
     * @param accel   GPUDetector.VideoAcceleration con la aceleración de hardware
     */
    protected void applyHardwareAcceleration(List<String> command, GPUDetector.VideoAcceleration accel) {
        switch (accel) {
            case VAAPI -> command.addAll(List.of("-vaapi_device", "/dev/dri/renderD128"));
            case NVIDIA -> command.addAll(List.of("-hwaccel", "cuda", "-hwaccel_output_format", "cuda"));
            default -> {
                // No hacemos nada
            }
        }
    }

    /**
     * Función para construir el stream map
     * 
     * @param profiles   List<ResolutionProfile> con los perfiles de resolución
     * @param tieneAudio Booleano con si hay audio
     * @return String con el stream map
     */
    protected String buildStreamMap(List<ResolutionProfile> profiles, boolean tieneAudio) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < profiles.size(); i++) {
            ResolutionProfile p = profiles.get(i);
            if (i > 0)
                sb.append(" ");

            // Si no hay audio, NO incluimos la referencia 'a:' en el stream map
            if (tieneAudio) {
                sb.append(String.format("v:%d,a:%d,name:%dx%d@%d", i, i, p.getWidth(), p.getHeight(), p.getFps()));
            } else {
                sb.append(String.format("v:%d,name:%dx%d@%d", i, p.getWidth(), p.getHeight(), p.getFps()));
            }
        }
        return sb.toString();
    }

    /**
     * Función para calcular los perfiles de resolución
     * 
     * @param totalPixels Integer con el número total de píxeles
     * @param inputFps    Integer con el FPS del flujo
     * @return List<ResolutionProfile> con los perfiles de resolución
     */
    protected List<ResolutionProfile> calculateResolutionPairs(int totalPixels, int inputFps) {
        return Arrays.stream(ResolutionProfile.values())
                .filter(r -> r.getWidth() * r.getHeight() <= totalPixels
                        && (r.getFps() == 30 || r.getFps() <= inputFps))
                .sorted((a, b) -> Integer.compare(b.getWidth() * b.getHeight(), a.getWidth() * a.getHeight()))
                .distinct().toList();
    }

    /**
     * Función para configurar la fuente de entrada
     * 
     * @param command  List<String> con el comando FFmpeg
     * @param path     String con la ruta del flujo
     * @param live     Booleano con el tipo de transmisión
     * @param settings String[] con la configuración de la transmisión
     */
    protected void configureInputSource(List<String> command, String path, boolean live, String[] settings) {
        if (live && !path.contains(FFMPEG_PIPE)) {
            command.add("-re");
        }

        if (path.contains(FFMPEG_PIPE) && settings != null) {
            command.addAll(List.of(
                    "-analyzeduration", "10000000", "-probesize", "5000000",
                    "-protocol_whitelist", "file,udp,rtp,stdin,fd",
                    "-f", "sdp", "-i", "-",
                    "-fflags", "+genpts", "-use_wallclock_as_timestamps", "1",
                    "-fps_mode", "passthrough"));
        } else {
            command.addAll(List.of("-i", path));
        }
    }

    /**
     * Función para crear el comando FFmpeg
     * 
     * @param inputFilePath String con la ruta del flujo
     * @param live          Booleano con el tipo de transmisión
     * @param videoSetting  String[] con la configuración de la transmisión
     * @return List<String> con el comando FFmpeg
     * @throws IOException
     * @throws InterruptedException
     * @throws InternalServerException
     */
    protected List<String> creaComandoFFmpeg(String inputFilePath, boolean live, String[] videoSetting)
            throws InternalServerException {

        String[] settings;
        boolean tieneAudio;

        // 1. Identificar si es un Pipe (Pion) o un flujo analizable (Archivo/RTMP)
        // El pipe:0 es el que causa el bloqueo con Pion si se intenta usar ffprobe
        if (inputFilePath.contains(FFMPEG_PIPE)) {
            // En WebRTC/Pion, confiamos en los settings pasados o valores por defecto
            settings = (videoSetting != null && videoSetting.length >= 3 && videoSetting[0] != null)
                    ? videoSetting
                    : new String[] { "1280", "720", "30" };
            tieneAudio = true; // Asumimos audio para WebRTC para preparar el grafo
        } else {
            // Para Archivos Y flujos RTMP (rtmp://...), usamos ffprobe
            // ffprobe funcionará con RTMP siempre que el servidor RTMP ya esté emitiendo
            settings = this.ffprobe(inputFilePath);
            tieneAudio = settings.length > 3 && settings[3] != null && !settings[3].isEmpty();
        }

        int inputWidth = Integer.parseInt(settings[0]);
        int inputHeight = Integer.parseInt(settings[1]);
        int inputFps = Integer.parseInt(settings[2]);

        // 2. Calcular perfiles y detectar aceleración
        List<ResolutionProfile> resolutionPairs = this.calculateResolutionPairs(inputWidth * inputHeight, inputFps);
        GPUDetector.VideoAcceleration accel = GPUDetector.detectAcceleration();

        // 3. Construcción del comando base
        List<String> command = new ArrayList<>();
        command.add("ffmpeg");
        command.addAll(List.of("-loglevel", "info"));

        applyHardwareAcceleration(command, accel);
        configureInputSource(command, inputFilePath, live, settings);

        // 4. Filtros y Mapeos (Usando la detección de audio anterior)
        command.add("-filter_complex");
        command.addAll(resolveFilters(accel, resolutionPairs));

        command.add("-var_stream_map");
        command.add(buildStreamMap(resolutionPairs, tieneAudio));

        // 5. Configuración HLS
        String hlsPlaylistType = live ? "event" : "vod";
        String hlsFlags = live ? "independent_segments+append_list+program_date_time" : "independent_segments";

        command.addAll(List.of(
                "-master_pl_name", "master.m3u8",
                "-f", "hls",
                "-hls_time", "2",
                "-hls_playlist_type", hlsPlaylistType,
                "-hls_flags", hlsFlags,
                "-hls_segment_type", "mpegts",
                "-hls_segment_filename", "%v/data%05d.ts",
                "%v/stream.m3u8"));

        // Guardar original si es live (RTMP o WebRTC)
        if (live) {
            command.addAll(
                    List.of(FFMPEG_MAP, "0:v?", FFMPEG_MAP, "0:a?", "-c:v", "copy", "-c:a", "aac", "original.mp4"));
        }

        if (logger.isInfoEnabled()) {
            logger.info("Comando FFmpeg generado para {}: {}", inputFilePath, String.join(" ", command));
        }

        return command;
    }

    /**
     * Función para crear el filtro CPU
     * 
     * @param profiles List<ResolutionProfile> con los perfiles de resolución
     * @return List<String> con los filtros FFmpeg
     */
    protected List<String> createCPUFilter(List<ResolutionProfile> profiles) {
        if (profiles == null || profiles.isEmpty())
            return Collections.emptyList();
        int n = profiles.size();
        List<String> filters = new ArrayList<>();
        StringBuilder graph = new StringBuilder();
        graph.append("[0:v]split=").append(n);
        for (int i = 0; i < n; i++)
            graph.append("[v").append(i + 1).append("]");
        for (int i = 0; i < n; i++) {
            ResolutionProfile rp = profiles.get(i);
            graph.append(";[v").append(i + 1).append("]scale=w=").append(rp.getWidth()).append(":h=")
                    .append(rp.getHeight()).append("[v").append(i + 1).append("out]");
        }
        filters.add(graph.toString());

        for (int i = 0; i < n; i++) {
            ResolutionProfile rp = profiles.get(i);
            filters.addAll(Arrays.asList(FFMPEG_MAP, "[v" + (i + 1) + "out]", FFMPEG_CODEC_VIDEO + i,
                    CODEC_LIBX264, FFMPEG_PROFILE_VIDEO + i,
                    rp.getProfile(), FFMPEG_LEVEL_VIDEO + i, rp.getLevel(), FFMPEG_BITRATE_VIDEO + i, rp.getBitrate(),
                    FFMPEG_MAXRATE_VIDEO + i,
                    rp.getMaxrate(), FFMPEG_BUFSIZE_VIDEO + i, rp.getBufsize(), FFMPEG_GOP, String.valueOf(rp.getFps()),
                    FFMPEG_KEYINT_MIN, String.valueOf(rp.getFps())));
        }

        for (int i = 0; i < n; i++) {
            filters.addAll(Arrays.asList(FFMPEG_MAP, FFMPEG_MAP_AUDIO_STREAM_0, FFMPEG_CODEC_AUDIO + i, "aac",
                    FFMPEG_BITRATE_AUDIO + i,
                    profiles.get(i).getAudioBitrate()));
            if (i == 0)
                filters.addAll(Arrays.asList("-ac", "2"));
        }
        return filters;
    }

    /**
     * Función para crear el filtro GPU Intel
     * 
     * @param profiles List<ResolutionProfile> con los perfiles de resolución
     * @return List<String> con los filtros FFmpeg
     */
    protected List<String> createIntelGPUFilter(List<ResolutionProfile> profiles) {
        List<String> filters = new ArrayList<>();
        // Forzamos nv12 para compatibilidad con streams yuv444p
        StringBuilder filtroBuilder = new StringBuilder("[0:v]format=nv12,hwupload,split=");
        filtroBuilder.append(profiles.size());

        for (int i = 0; i < profiles.size(); i++)
            filtroBuilder.append("[v").append(i + 1).append("]");
        for (int i = 0; i < profiles.size(); i++) {
            filtroBuilder.append("; [v").append(i + 1).append("]scale_vaapi=w=").append(profiles.get(i).getWidth())
                    .append(":h=").append(profiles.get(i).getHeight()).append("[v").append(i + 1).append("out]");
        }
        filters.add(filtroBuilder.toString());

        for (int i = 0; i < profiles.size(); i++) {
            ResolutionProfile rp = profiles.get(i);
            filters.addAll(Arrays.asList(FFMPEG_MAP, "[v" + (i + 1) + "out]", FFMPEG_CODEC_VIDEO + i, "h264_vaapi",
                    FFMPEG_PROFILE_VIDEO + i,
                    rp.getProfile(), FFMPEG_LEVEL_VIDEO + i, rp.getLevel(), FFMPEG_BITRATE_VIDEO + i, rp.getBitrate(),
                    FFMPEG_MAXRATE_VIDEO + i,
                    rp.getMaxrate(), FFMPEG_BUFSIZE_VIDEO + i, rp.getBufsize(), FFMPEG_GOP, String.valueOf(rp.getFps()),
                    FFMPEG_KEYINT_MIN, String.valueOf(rp.getFps())));
        }

        for (int i = 0; i < profiles.size(); i++) {
            // Usamos '?' para que no falle si no hay audio, aunque en var_stream_map ya lo
            // gestionamos
            filters.addAll(Arrays.asList(FFMPEG_MAP, FFMPEG_MAP_AUDIO_STREAM_0, FFMPEG_CODEC_AUDIO + i, "aac",
                    FFMPEG_BITRATE_AUDIO + i,
                    profiles.get(i).getAudioBitrate()));
            if (i == 0)
                filters.addAll(Arrays.asList("-ac", "2"));
        }
        return filters;
    }

    /**
     * Función para crear el filtro GPU NVIDIA
     * 
     * @param profiles List<ResolutionProfile> con los perfiles de resolución
     * @return List<String> con los filtros FFmpeg
     */
    protected List<String> createNvidiaGPUFilter(List<ResolutionProfile> profiles) {
        if (profiles == null || profiles.isEmpty())
            return Collections.emptyList();
        List<String> filters = new ArrayList<>();
        int n = profiles.size();
        StringBuilder filtro = new StringBuilder();
        filtro.append("[0:v]format=nv12,hwupload_cuda,split=").append(n);
        for (int i = 0; i < n; i++)
            filtro.append("[v").append(i + 1).append("]");
        for (int i = 0; i < n; i++) {
            ResolutionProfile rp = profiles.get(i);
            filtro.append(";[v").append(i + 1).append("]").append("scale_cuda=w=").append(rp.getWidth()).append(":h=")
                    .append(rp.getHeight()).append("[v").append(i + 1).append("out]");
        }
        filters.add(filtro.toString());

        for (int i = 0; i < n; i++) {
            ResolutionProfile rp = profiles.get(i);
            filters.addAll(Arrays.asList(FFMPEG_MAP, "[v" + (i + 1) + "out]", FFMPEG_CODEC_VIDEO + i, "h264_nvenc",
                    FFMPEG_PROFILE_VIDEO + i,
                    rp.getProfile(), FFMPEG_LEVEL_VIDEO + i, rp.getLevel(), FFMPEG_BITRATE_VIDEO + i, rp.getBitrate(),
                    FFMPEG_MAXRATE_VIDEO + i,
                    rp.getMaxrate(), FFMPEG_BUFSIZE_VIDEO + i, rp.getBufsize(), FFMPEG_GOP, String.valueOf(rp.getFps()),
                    FFMPEG_KEYINT_MIN, String.valueOf(rp.getFps())));
        }

        for (int i = 0; i < n; i++) {
            filters.addAll(Arrays.asList(FFMPEG_MAP, FFMPEG_MAP_AUDIO_STREAM_0, FFMPEG_CODEC_AUDIO + i, "aac",
                    FFMPEG_BITRATE_AUDIO + i,
                    profiles.get(i).getAudioBitrate()));
            if (i == 0)
                filters.addAll(Arrays.asList("-ac", "2"));
        }
        return filters;
    }

    protected String[] ffprobe(String inputFilePath)
            throws InternalServerException {
        String width = null;
        String height = null;
        String fps = null;
        String audioCodec = null;

        logger.info("Obteniendo la resolución del video con ffprobe");
        ProcessBuilder processBuilder = new ProcessBuilder("ffprobe",
                "-v", "error",
                "-show_entries", "stream=width,height,avg_frame_rate,codec_type,codec_name",
                "-of", "csv=p=0", inputFilePath);
        processBuilder.redirectErrorStream(true);
        Process process;
        try {
            process = processBuilder.start();
        } catch (Exception e) {
            logger.error("Error al ejecutar ffprobe: {}", e.getMessage());
            throw new InternalServerException("Error al ejecutar ffprobe");
        }

        try {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    logger.info("FFProbe line: {}", line);
                    String[] parts = line.split(",");
                    if (parts.length >= 5 && "video".equals(parts[1])) {
                        width = parts[2];
                        height = parts[3];
                        String[] frameRateParts = parts[4].split("/");
                        if (frameRateParts.length == 2) {
                            try {
                                double num = Double.parseDouble(frameRateParts[0]);
                                double den = Double.parseDouble(frameRateParts[1]);
                                if (den != 0) {
                                    fps = String.valueOf((int) Math.round(num / den));
                                }
                            } catch (NumberFormatException e) {
                                logger.warn("Error parseando FPS: {}", parts[2]);
                            }
                        }
                    } else if (parts.length >= 3 && "audio".equals(parts[1])) {
                        audioCodec = parts[0];
                    }
                }
            }

            process.waitFor();
            if (width == null || height == null || fps == null) {
                throw new InternalServerException("No se pudo obtener la resolución del streaming");
            }

            logger.info("Resolución: {}x{}@{} | Audio: {}", width, height, fps,
                    (audioCodec != null ? audioCodec : "NONE"));
            return new String[] { width, height, fps, audioCodec };
        } catch (IOException e) {
            throw new InternalServerException("Error al leer la salida de ffprobe: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InternalServerException("FFprobe se interrumpió: " + e.getMessage());
        }
    }

    /**
     * Función para resolver los filtros
     * 
     * @param accel    GPUDetector.VideoAcceleration con la aceleración de hardware
     * @param profiles List<ResolutionProfile> con los perfiles de resolución
     * @return List<String> con los filtros FFmpeg
     * @throws IOException
     * @throws InterruptedException
     */
    protected List<String> resolveFilters(GPUDetector.VideoAcceleration accel, List<ResolutionProfile> profiles) {
        return switch (accel) {
            case VAAPI -> createIntelGPUFilter(profiles);
            case NVIDIA -> createNvidiaGPUFilter(profiles);
            default -> createCPUFilter(profiles);
        };
    }
}
