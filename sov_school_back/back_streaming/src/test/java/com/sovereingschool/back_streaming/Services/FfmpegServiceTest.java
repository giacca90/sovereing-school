package com.sovereingschool.back_streaming.Services;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.MockedConstruction;
import org.mockito.junit.jupiter.MockitoExtension;

import com.sovereingschool.back_common.Exceptions.InternalServerException;
import com.sovereingschool.back_streaming.Models.ResolutionProfile;
import com.sovereingschool.back_streaming.Utils.GPUDetector;

@ExtendWith(MockitoExtension.class)
class FfmpegServiceTest {

    @InjectMocks
    private FfmpegService ffmpegService;

    @Test
    @DisplayName("Éxito: buildStreamMap con y sin audio")
    void testBuildStreamMap() {
        List<ResolutionProfile> profiles = List.of(ResolutionProfile.RES_720P_30, ResolutionProfile.RES_360P_30);
        
        String withAudio = ffmpegService.buildStreamMap(profiles, true);
        assertTrue(withAudio.contains("v:0,a:0"));
        assertTrue(withAudio.contains("v:1,a:1"));

        String noAudio = ffmpegService.buildStreamMap(profiles, false);
        assertTrue(noAudio.contains("v:0,name:1280x720@30"));
        assertFalse(noAudio.contains("a:0"));
    }

    @Test
    @DisplayName("Cobertura: createNvidiaGPUFilter con lista vacía")
    void testCreateNvidiaGPUFilterEmptyProfiles() {
        List<ResolutionProfile> profiles = Collections.emptyList();
        List<String> result = ffmpegService.createNvidiaGPUFilter(profiles);
        assertTrue(result.isEmpty());
    }

    @Test
    @DisplayName("Cobertura: createIntelGPUFilter con perfiles")
    void testCreateIntelGPUFilter() {
        List<ResolutionProfile> profiles = List.of(ResolutionProfile.RES_720P_30);
        List<String> result = ffmpegService.createIntelGPUFilter(profiles);
        assertFalse(result.isEmpty());
        assertTrue(result.toString().contains("h264_vaapi"));
    }

    @Test
    @DisplayName("Cobertura: createNvidiaGPUFilter con perfiles")
    void testCreateNvidiaGPUFilter() {
        List<ResolutionProfile> profiles = List.of(ResolutionProfile.RES_720P_30);
        List<String> result = ffmpegService.createNvidiaGPUFilter(profiles);
        assertFalse(result.isEmpty());
        assertTrue(result.toString().contains("h264_nvenc"));
    }

    @Test
    @DisplayName("Cobertura: createCPUFilter con perfiles")
    void testCreateCPUFilter() {
        List<ResolutionProfile> profiles = List.of(ResolutionProfile.RES_720P_30);
        List<String> result = ffmpegService.createCPUFilter(profiles);
        assertFalse(result.isEmpty());
        assertTrue(result.toString().contains("libx264"));
    }

    @Test
    @DisplayName("Cobertura: configureInputSource con varias ramas")
    void testConfigureInputSourceCoverage() {
        List<String> command = new java.util.ArrayList<>();
        ffmpegService.configureInputSource(command, "rtmp://test", true, null);
        assertTrue(command.contains("-re"));

        List<String> commandPipe = new java.util.ArrayList<>();
        ffmpegService.configureInputSource(commandPipe, "pipe:0", true, new String[] { "1280", "720", "30" });
        assertTrue(commandPipe.contains("-f"));
        assertTrue(commandPipe.contains("sdp"));
    }

    @Test
    @DisplayName("Cobertura: applyHardwareAcceleration todas las ramas")
    void testApplyHardwareAccelerationCoverage() {
        List<String> command = new java.util.ArrayList<>();
        ffmpegService.applyHardwareAcceleration(command, GPUDetector.VideoAcceleration.VAAPI);
        assertTrue(command.contains("/dev/dri/renderD128"));

        List<String> commandNvidia = new java.util.ArrayList<>();
        ffmpegService.applyHardwareAcceleration(commandNvidia, GPUDetector.VideoAcceleration.NVIDIA);
        assertTrue(commandNvidia.contains("cuda"));
    }

    @Test
    @DisplayName("Cobertura: creaComandoFFmpeg - flujos variados")
    void testCreaComandoFFmpegCoverage() throws Exception {
        FfmpegService spyService = spy(ffmpegService);
        doReturn(new String[] { "1280", "720", "30", "aac" }).when(spyService).ffprobe(anyString());

        List<String> command = spyService.creaComandoFFmpeg("video.mp4", false, null);
        assertTrue(command.contains("vod"));
        assertTrue(command.contains("independent_segments"));
        assertFalse(command.contains("original.mp4"));

        List<String> commandLive = spyService.creaComandoFFmpeg("rtmp://test", true, new String[] { "1920", "1080", "60" });
        assertTrue(commandLive.contains("event"));
        assertTrue(commandLive.contains("original.mp4"));
    }

    @Test
    @DisplayName("Cobertura: creaComandoFFmpeg con pipe y settings nulos")
    void testCreaComandoFFmpegPipeDefaultSettings() throws Exception {
        FfmpegService spyService = spy(ffmpegService);

        List<String> command1 = spyService.creaComandoFFmpeg("pipe:0", true, null);
        assertTrue(command1.toString().contains("1280x720@30"));

        List<String> command2 = spyService.creaComandoFFmpeg("pipe:0", true, new String[] { "800" });
        assertTrue(command2.toString().contains("1280x720@30"));

        List<String> command3 = spyService.creaComandoFFmpeg("pipe:0", true, new String[] { null, "720", "30" });
        assertTrue(command3.toString().contains("1280x720@30"));
    }

    @Nested
    class FfprobeTests {

        @Test
        @DisplayName("Error: ffprobe lanza IOException al leer")
        void ffprobe_readIOException() throws Exception {
            Process mockProcess = mock(Process.class);
            InputStream mockIn = mock(InputStream.class);
            when(mockIn.read(any(byte[].class), anyInt(), anyInt())).thenThrow(new IOException("Read error"));
            when(mockProcess.getInputStream()).thenReturn(mockIn);

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                    (mock, context) -> {
                        when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                        when(mock.start()).thenReturn(mockProcess);
                    })) {
                assertThrows(InternalServerException.class, () -> ffmpegService.ffprobe("video.mp4"));
            }
        }

        @Test
        @DisplayName("Error: ffprobe interrumpido")
        void ffprobe_interrupted() throws Exception {
            Process mockProcess = mock(Process.class);
            when(mockProcess.getInputStream())
                    .thenReturn(new ByteArrayInputStream("1280,720,30/1,video,h264\n".getBytes()));
            when(mockProcess.waitFor()).thenThrow(new InterruptedException("Interrupted"));

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                    (mock, context) -> {
                        when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                        when(mock.start()).thenReturn(mockProcess);
                    })) {
                assertThrows(InternalServerException.class, () -> ffmpegService.ffprobe("video.mp4"));
                assertTrue(Thread.interrupted());
            }
        }

        @Test
        @DisplayName("Cobertura: ffprobe con FPS malformados")
        void ffprobe_numberFormatException() throws Exception {
            Process mockProcess = mock(Process.class);
            String output = "1280,720,invalid,video,h264\n" +
                    "1280,720,30/0,video,h264\n" +
                    "1280,720,60/2,video,h264\n";
            when(mockProcess.getInputStream()).thenReturn(new ByteArrayInputStream(output.getBytes()));

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                    (mock, context) -> {
                        when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                        when(mock.start()).thenReturn(mockProcess);
                    })) {
                String[] result = ffmpegService.ffprobe("video.mp4");
                assertEquals("30", result[2]);
            }
        }

        @Test
        @DisplayName("Error: ffprobe no encuentra stream de video")
        void ffprobe_noVideoFound() throws Exception {
            Process mockProcess = mock(Process.class);
            String output = ",,,audio,aac\n";
            when(mockProcess.getInputStream()).thenReturn(new ByteArrayInputStream(output.getBytes()));

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class,
                    (mock, context) -> {
                        when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                        when(mock.start()).thenReturn(mockProcess);
                    })) {
                assertThrows(InternalServerException.class, () -> ffmpegService.ffprobe("video.mp4"));
            }
        }

        @Test
        @DisplayName("Error: ffprobe lanza IOException al iniciar")
        void ffprobe_startIOException() throws Exception {
            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class, (mock, context) -> {
                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                when(mock.start()).thenThrow(new IOException("Cannot start process"));
            })) {
                InternalServerException exception = assertThrows(InternalServerException.class,
                        () -> ffmpegService.ffprobe("some/path/video.mp4"));
                assertTrue(exception.getMessage().contains("Error al ejecutar ffprobe"));
            }
        }

        @Test
        @DisplayName("Error: ffprobe no devuelve resolución completa")
        void ffprobe_incompleteResolution() throws Exception {
            Process mockProcess = mock(Process.class);
            when(mockProcess.getInputStream())
                    .thenReturn(new ByteArrayInputStream("video,codec,null,null,null\n".getBytes()));
            when(mockProcess.waitFor()).thenReturn(0);

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class, (mock, context) -> {
                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                when(mock.start()).thenReturn(mockProcess);
            })) {
                InternalServerException exception = assertThrows(InternalServerException.class,
                        () -> ffmpegService.ffprobe("some/path/video.mp4"));
                assertTrue(exception.getMessage().contains("No se pudo obtener la resolución del streaming"));
            }
        }

        @Test
        @DisplayName("Error: IOException al leer la salida de ffprobe")
        void ffprobe_readOutputError() throws Exception {
            Process mockProcess = mock(Process.class);
            when(mockProcess.getInputStream()).thenReturn(new java.io.InputStream() {
                @Override
                public int read() throws IOException {
                    throw new IOException("Error reading stream");
                }
            });

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class, (mock, context) -> {
                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                when(mock.start()).thenReturn(mockProcess);
            })) {
                InternalServerException exception = assertThrows(InternalServerException.class,
                        () -> ffmpegService.ffprobe("some/path/video.mp4"));
                assertTrue(exception.getMessage().contains("Error al leer la salida de ffprobe"));
            }
        }

        @Test
        @DisplayName("Error: InterruptedException durante waitFor de ffprobe")
        void ffprobe_interrupted_waitFor() throws Exception {
            Process mockProcess = mock(Process.class);
            when(mockProcess.getInputStream())
                    .thenReturn(new ByteArrayInputStream("1280,720,30/1,video,h264\n,,,audio,aac\n".getBytes()));
            when(mockProcess.waitFor()).thenThrow(new InterruptedException("FFprobe interrupted"));

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class, (mock, context) -> {
                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                when(mock.start()).thenReturn(mockProcess);
            })) {
                InternalServerException exception = assertThrows(InternalServerException.class,
                        () -> ffmpegService.ffprobe("some/path/video.mp4"));
                assertTrue(exception.getMessage().contains("FFprobe se interrumpió"));
                assertTrue(Thread.currentThread().isInterrupted());
            }
        }

        @Test
        @DisplayName("Éxito: ffprobe con audio codec null")
        void ffprobe_success_noAudioCodec() throws Exception {
            Process mockProcess = mock(Process.class);
            String ffprobeOutput = "1280,720,30/1,video,h264\n";
            when(mockProcess.getInputStream()).thenReturn(new ByteArrayInputStream(ffprobeOutput.getBytes()));
            when(mockProcess.waitFor()).thenReturn(0);

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class, (mock, context) -> {
                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                when(mock.start()).thenReturn(mockProcess);
            })) {
                String[] result = ffmpegService.ffprobe("some/path/video.mp4");
                assertArrayEquals(new String[] { "1280", "720", "30", null }, result);
            }
        }

        @Test
        @DisplayName("Éxito: ffprobe con fps calculado correctamente")
        void ffprobe_success_fpsCalculated() throws Exception {
            Process mockProcess = mock(Process.class);
            String ffprobeOutput = "1280,720,60000/1001,video,h264\n";
            when(mockProcess.getInputStream()).thenReturn(new ByteArrayInputStream(ffprobeOutput.getBytes()));
            when(mockProcess.waitFor()).thenReturn(0);

            try (MockedConstruction<ProcessBuilder> pbMock = mockConstruction(ProcessBuilder.class, (mock, context) -> {
                when(mock.redirectErrorStream(anyBoolean())).thenReturn(mock);
                when(mock.start()).thenReturn(mockProcess);
            })) {
                String[] result = ffmpegService.ffprobe("some/path/video.mp4");
                assertArrayEquals(new String[] { "1280", "720", "60", null }, result);
            }
        }
    }
}
