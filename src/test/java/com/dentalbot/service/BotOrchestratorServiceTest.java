package com.dentalbot.service;

import com.dentalbot.domain.entity.Especialista;
import com.dentalbot.domain.entity.MensajeProcesado;
import com.dentalbot.domain.entity.UsuarioAutorizado;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.domain.repository.MensajeProcesadoRepository;
import com.dentalbot.domain.repository.UsuarioAutorizadoRepository;
import com.dentalbot.dto.finanzas.ResultadoPreRegistroDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO.ItemMovimientoDTO;
import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO.TipoEvento;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class BotOrchestratorServiceTest {

    private static final String TELEFONO = "5215512345678";
    private static final String PHONE_ID = "1234567890";
    private static final String WAMID = "wamid.ABC";

    @Mock private WebhookParserService webhookParserService;
    @Mock private UsuarioAutorizadoRepository usuarioAutorizadoRepository;
    @Mock private MensajeProcesadoRepository mensajeProcesadoRepository;
    @Mock private EspecialistaRepository especialistaRepository;
    @Mock private FinanzasDomainService finanzasDomainService;
    @Mock private WhatsAppClientService whatsAppClientService;
    @Mock private GeminiClientService geminiClientService;

    @InjectMocks private BotOrchestratorService orchestrator;

    private EventoWhatsAppDTO eventoAudio() {
        return new EventoWhatsAppDTO(WAMID, PHONE_ID, TELEFONO, TipoEvento.AUDIO, "media-1", "audio/ogg", null, null);
    }

    private UsuarioAutorizado usuario() {
        return new UsuarioAutorizado(1L, 10L, TELEFONO, "Doctor", "DOCTOR", true);
    }

    @Test
    void flujoAudioCompletoTerminaEnBotones() {
        Map<String, Object> payload = Map.of();
        UUID lote = UUID.randomUUID();
        Especialista esp = new Especialista();
        esp.setNombre("Dra. Laura");
        ExtraccionFinancieraDTO extraccion = new ExtraccionFinancieraDTO(List.of(new ItemMovimientoDTO(
            TipoMovimiento.INGRESO, "Ortodoncia", "Juan", "Dra. Laura",
            new BigDecimal("2000.00"), new BigDecimal("400.00"), MetodoPago.EFECTIVO)));
        byte[] bytes = new byte[]{1, 2, 3};

        when(webhookParserService.parsearPayload(payload)).thenReturn(Optional.of(eventoAudio()));
        when(usuarioAutorizadoRepository.findByTelefonoAndActivoTrue(TELEFONO)).thenReturn(Optional.of(usuario()));
        when(mensajeProcesadoRepository.existsById(WAMID)).thenReturn(false);
        when(whatsAppClientService.descargarMedia("media-1")).thenReturn(bytes);
        when(especialistaRepository.findByClinicaIdAndActivoTrue(10L)).thenReturn(List.of(esp));
        when(geminiClientService.extraerMovimientos(bytes, "audio/ogg", List.of("Dra. Laura"))).thenReturn(extraccion);
        when(finanzasDomainService.crearLotePendiente(10L, TELEFONO, extraccion))
            .thenReturn(new ResultadoPreRegistroDTO(lote, 1, "resumen"));

        orchestrator.procesarPayloadWebhookAsync(payload);

        verify(mensajeProcesadoRepository).save(any(MensajeProcesado.class));
        verify(whatsAppClientService).enviarBotonesConfirmacion(PHONE_ID, TELEFONO, "resumen", lote);
    }

    @Test
    void wamidDuplicadoEsIgnorado() {
        Map<String, Object> payload = Map.of();
        when(webhookParserService.parsearPayload(payload)).thenReturn(Optional.of(eventoAudio()));
        when(usuarioAutorizadoRepository.findByTelefonoAndActivoTrue(TELEFONO)).thenReturn(Optional.of(usuario()));
        when(mensajeProcesadoRepository.existsById(WAMID)).thenReturn(true);

        orchestrator.procesarPayloadWebhookAsync(payload);

        verify(mensajeProcesadoRepository, never()).save(any());
        verifyNoInteractions(geminiClientService, whatsAppClientService, finanzasDomainService);
    }

    @Test
    void telefonoNoAutorizadoSeBloqueaAntesDeGemini() {
        Map<String, Object> payload = Map.of();
        when(webhookParserService.parsearPayload(payload)).thenReturn(Optional.of(eventoAudio()));
        when(usuarioAutorizadoRepository.findByTelefonoAndActivoTrue(TELEFONO)).thenReturn(Optional.empty());

        orchestrator.procesarPayloadWebhookAsync(payload);

        verifyNoInteractions(geminiClientService, whatsAppClientService, finanzasDomainService);
        verify(mensajeProcesadoRepository, never()).save(any());
        verify(geminiClientService, never()).extraerMovimientos(any(), anyString(), anyList());
    }

    @Test
    void contingenciaRnf01CuandoGeminiLanzaExcepcion() {
        Map<String, Object> payload = Map.of();
        byte[] bytes = new byte[]{1, 2, 3};

        when(webhookParserService.parsearPayload(payload)).thenReturn(Optional.of(eventoAudio()));
        when(usuarioAutorizadoRepository.findByTelefonoAndActivoTrue(TELEFONO)).thenReturn(Optional.of(usuario()));
        when(mensajeProcesadoRepository.existsById(WAMID)).thenReturn(false);
        when(whatsAppClientService.descargarMedia("media-1")).thenReturn(bytes);
        when(especialistaRepository.findByClinicaIdAndActivoTrue(10L)).thenReturn(List.of());
        when(geminiClientService.extraerMovimientos(bytes, "audio/ogg", List.of()))
            .thenThrow(new RuntimeException("Gemini caído"));

        orchestrator.procesarPayloadWebhookAsync(payload);

        verify(whatsAppClientService).enviarTexto(PHONE_ID, TELEFONO, BotOrchestratorService.MENSAJE_CONTINGENCIA);
        verify(whatsAppClientService, never()).enviarBotonesConfirmacion(anyString(), anyString(), anyString(), any());
        verifyNoInteractions(finanzasDomainService);
    }
}
