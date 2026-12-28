package com.sovereingschool.back_streaming.Services;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockConstruction;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import com.sovereingschool.back_common.Exceptions.InternalServerException;
import com.sovereingschool.back_common.Exceptions.NotFoundException;
import com.sovereingschool.back_common.Models.Clase;
import com.sovereingschool.back_common.Models.Curso;
import com.sovereingschool.back_common.Repositories.ClaseRepository;
import com.sovereingschool.back_streaming.Repositories.UsuarioCursosRepository;

/**
 * Pruebas unitarias para {@link StreamingService}.
 */
@ExtendWith(MockitoExtension.class)
class StreamingServiceTest {

    @Mock
    private ClaseRepository claseRepo;

    @Mock
    private UsuarioCursosRepository usuarioCursosRepository;

    @Mock
    private FfmpegService ffmpegService;

    @InjectMocks
    private StreamingService streamingService;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        String uploadDir = tempDir.toString();
        ReflectionTestUtils.setField(streamingService, "uploadDir", uploadDir);
    }

    @Nested
    class ConvertVideosTests {
        Clase clase1;
        Clase clase2;
        Clase clase3;
        Curso curso;

        @BeforeEach
        void setUp() {
            clase1 = new Clase();
            clase1.setIdClase(1L);
            clase1.setNombreClase("Clase 1");
            clase1.setTipoClase(0);
            clase1.setDireccionClase("https://www.youtube.com/watch?v=dQw4w9WgXcQ.m3u8");

            clase2 = new Clase();
            clase2.setIdClase(2L);
            clase2.setNombreClase("Clase 2");
            clase2.setTipoClase(0);
            clase2.setDireccionClase("video.mp4");

            clase3 = new Clase();
            clase3.setIdClase(3L);
            clase3.setNombreClase("Clase 3");
            clase3.setTipoClase(0);
            clase3.setDireccionClase("");

            curso = new Curso();
            curso.setIdCurso(1L);
            curso.setNombreCurso("Curso 1");
            curso.setClasesCurso(Arrays.asList(clase1, clase2, clase3));
        }

        @Test
        void convertVideos_ShouldConvertSuccessfully() throws Exception {
            java.util.concurrent.Executor directExecutor = Runnable::run;
            ReflectionTestUtils.setField(streamingService, "executor", directExecutor);

            Clase claseSkip = new Clase();
            claseSkip.setIdClase(1L);
            claseSkip.setDireccionClase("ya_procesado.m3u8");

            Clase claseProcesable = new Clase();
            claseProcesable.setIdClase(2L);
            claseProcesable.setDireccionClase("video.mp4");

            curso.setClasesCurso(List.of(claseSkip, claseProcesable));

            when(ffmpegService.creaComandoFFmpeg(anyString(), eq(false), isNull()))
                    .thenReturn(List.of("ffmpeg", "-i", "input.mp4"));

            Process mockProcess = mock(Process.class);
            String ffmpegLog = "frame=   50 fps=0.0 q=-1.0 size= 512kB time=00:00:01.00\n" +
                    "frame=  100 fps= 45 q=-1.0 size= 1024kB time=00:00:02.00\n" +
                    "conversion complete\n";
            when(mockProcess.getInputStream()).thenReturn(new ByteArrayInputStream(ffmpegLog.getBytes()));
            when(mockProcess.waitFor()).thenReturn(0);

            try (MockedStatic<Files> filesMock = mockStatic(Files.class);
                    MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                            (mock, context) -> {
                                when(mock.directory(any(File.class))).thenReturn(mock);
                                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                                when(mock.start()).thenReturn(mockProcess);
                            })) {

                filesMock.when(() -> Files.createDirectories(any())).thenReturn(null);
                filesMock.when(() -> Files.move(any(), any(), any())).thenReturn(null);
                filesMock.when(() -> Files.exists(any())).thenReturn(true);

                streamingService.convertVideos(curso);

                verify(claseRepo, times(1)).save(any(Clase.class));
                assertTrue(claseProcesable.getDireccionClase().contains("master.m3u8"));
                assertTrue(claseSkip.getDireccionClase().endsWith(".m3u8"));
            }
        }

        @Test
        void convertVideosTest_error_noClases() {
            curso.setClasesCurso(null);
            assertThrows(NotFoundException.class, () -> streamingService.convertVideos(curso));
        }
    }

    @Nested
    class StartLiveStreamingFromStreamTests {

        @Test
        @DisplayName("Éxito: Iniciar Streaming RTMP")
        void startLiveStreamingFromStream_RTMP() throws Exception {
            String streamId = "user_rtmp_123";
            String rtmpUrl = "rtmp://servidor/live/stream";
            String[] videoSetting = { "1280", "720", "30" };

            ReflectionTestUtils.setField(streamingService, "executor", (java.util.concurrent.Executor) Runnable::run);
            Clase claseMock = createMockClase(1L, 100L, "Clase RTMP");
            when(claseRepo.findByDireccionClase(streamId)).thenReturn(Optional.of(claseMock));

            when(ffmpegService.creaComandoFFmpeg(eq(rtmpUrl), eq(true), eq(videoSetting)))
                    .thenReturn(List.of("ffmpeg", "-i", rtmpUrl));

            Process mockFfmpeg = mock(Process.class);
            when(mockFfmpeg.getInputStream()).thenAnswer(inv -> new ByteArrayInputStream("ffmpeg log\n".getBytes()));

            try (MockedStatic<Files> filesMock = mockStatic(Files.class);
                    MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                            (mock, context) -> {
                                when(mock.start()).thenReturn(mockFfmpeg);
                                when(mock.directory(any())).thenReturn(mock);
                                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                            })) {

                filesMock.when(() -> Files.exists(any())).thenReturn(true);
                filesMock.when(() -> Files.createDirectories(any())).thenReturn(null);

                streamingService.startLiveStreamingFromStream(streamId, rtmpUrl, videoSetting);

                verify(claseRepo).updateClase(eq(100L), anyString(), anyInt(), contains("master.m3u8"), anyInt());
            }
        }

        @Test
        @DisplayName("Cobertura total: WebRTC con pipe")
        void startLiveStreamingFromStream_Pion() throws Exception {
            String streamId = "webrtc_session_789";
            byte[] sdpData = "v=0\nsdp_content".getBytes();
            InputStream sdpInput = new ByteArrayInputStream(sdpData);

            ReflectionTestUtils.setField(streamingService, "executor", (java.util.concurrent.Executor) Runnable::run);

            Clase claseMock = createMockClase(1L, 789L, "Test WebRTC");
            when(claseRepo.findByDireccionClase(streamId)).thenReturn(Optional.of(claseMock));

            when(ffmpegService.creaComandoFFmpeg(eq("pipe:0"), eq(true), any()))
                    .thenReturn(List.of("ffmpeg", "-i", "pipe:0"));

            Process mockProcess = mock(Process.class);
            java.io.ByteArrayOutputStream processInputCollector = new java.io.ByteArrayOutputStream();

            String ffmpegLog = "ffmpeg version 6.0 Copyright (c) 2000-2023 the FFmpeg developers\n" +
                    "built with gcc 11\n";

            when(mockProcess.getInputStream()).thenReturn(new ByteArrayInputStream(ffmpegLog.getBytes()));
            when(mockProcess.getOutputStream()).thenReturn(processInputCollector);

            try (MockedStatic<Files> filesMock = mockStatic(Files.class);
                    MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                            (mock, context) -> {
                                when(mock.directory(any())).thenReturn(mock);
                                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                                when(mock.start()).thenReturn(mockProcess);
                            })) {

                filesMock.when(() -> Files.exists(any())).thenReturn(true);

                streamingService.startLiveStreamingFromStream(streamId, sdpInput, new String[] { "1280", "720", "30" });

                byte[] result = processInputCollector.toByteArray();
                assertTrue(result.length > 0);
                assertArrayEquals(sdpData, result);
            }
        }
    }

    @Nested
    class StopFFmpegProcessForUserTests {
        @Test
        @DisplayName("Éxito: Detener proceso FFmpeg existente")
        void stopFFmpegProcess_success() throws Exception {
            String sessionId = "123";
            Process mockProcess = mock(Process.class);
            Map<String, Process> processes = (Map<String, Process>) ReflectionTestUtils.getField(streamingService,
                    "ffmpegProcesses");
            processes.put(sessionId, mockProcess);

            when(mockProcess.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)).thenReturn(true);

            streamingService.stopFFmpegProcessForUser("user_stream_123");

            verify(mockProcess).destroy();
            assertTrue(processes.isEmpty());
        }

        @Test
        @DisplayName("Error: stopFFmpegProcessForUser interrumpido")
        void stopFFmpegProcess_interrupted() throws Exception {
            String sessionId = "123";
            Process mockProcess = mock(Process.class);
            Map<String, Process> processes = (Map<String, Process>) ReflectionTestUtils.getField(streamingService,
                    "ffmpegProcesses");
            processes.put(sessionId, mockProcess);

            when(mockProcess.waitFor(3, java.util.concurrent.TimeUnit.SECONDS))
                    .thenThrow(new InterruptedException("Interrupted"));

            assertThrows(InternalServerException.class,
                    () -> streamingService.stopFFmpegProcessForUser("user_stream_123"));
            assertTrue(Thread.interrupted());
        }
    }

    @Nested
    class GetPreviewTests {
        @Test
        @DisplayName("Error: getPreview interrumpido")
        void getPreview_interrupted() throws Exception {
            String idPreview = "preview1";
            try (MockedStatic<Files> filesMock = mockStatic(Files.class)) {
                filesMock.when(() -> Files.exists(any(Path.class))).thenReturn(false);

                Thread.currentThread().interrupt();

                assertThrows(InternalServerException.class, () -> streamingService.getPreview(idPreview));
                assertTrue(Thread.interrupted());
            }
        }
    }

    @Test
    @DisplayName("Error: orElseThrow en startLiveStreamingFromStream")
    void testStartLiveStreamingFromStream_NotFound() {
        when(claseRepo.findByDireccionClase("non-existent")).thenReturn(Optional.empty());
        assertThrows(com.sovereingschool.back_common.Exceptions.RepositoryException.class,
                () -> streamingService.startLiveStreamingFromStream("non-existent", "test", null));
    }

    @Test
    @DisplayName("Cobertura: startLiveStreamingFromStream con entrada no soportada")
    void startLiveStreamingFromStream_UnsupportedInput() throws Exception {
        String streamId = "test_123";
        Clase claseMock = createMockClase(1L, 100L, "Test");
        when(claseRepo.findByDireccionClase(streamId)).thenReturn(Optional.of(claseMock));

        streamingService.startLiveStreamingFromStream(streamId, 123, null);

        verify(claseRepo, times(1)).findByDireccionClase(streamId);
    }

    @Test
    @DisplayName("Éxito: Registrar progreso correctamente")
    void registrarProgreso_success() {
        Long idUsuario = 1L;
        Long idCurso = 10L;
        Long idClase = 100L;
        int segmentIndex = 5;

        streamingService.registrarProgreso(idUsuario, idCurso, idClase, segmentIndex);

        verify(usuarioCursosRepository).updateProgress(idUsuario, idCurso, idClase, segmentIndex);
    }

    private Clase createMockClase(Long cursoId, Long claseId, String nombre) {
        Curso curso = new Curso();
        curso.setIdCurso(cursoId);

        Clase clase = new Clase();
        clase.setIdClase(claseId);
        clase.setNombreClase(nombre);
        clase.setCursoClase(curso);
        clase.setTipoClase(0);
        clase.setPosicionClase(1);
        return clase;
    }
}
