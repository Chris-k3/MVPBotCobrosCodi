package com.dentalbot.service.cobros;

import com.dentalbot.domain.entity.CobroCodi;
import com.dentalbot.domain.entity.Transaccion;
import com.dentalbot.domain.entity.UsuarioAutorizado;
import com.dentalbot.domain.enums.EstadoTransaccion;
import com.dentalbot.domain.enums.MetodoPago;
import com.dentalbot.domain.enums.TipoMovimiento;
import com.dentalbot.domain.repository.EspecialistaRepository;
import com.dentalbot.domain.repository.TransaccionRepository;
import com.dentalbot.dto.cobros.CorteCajaCodiDTO;
import com.dentalbot.dto.cobros.InterpretacionMensajeDTO;
import com.dentalbot.dto.cobros.InterpretacionMensajeDTO.ItemCobroDTO;
import com.dentalbot.dto.finanzas.ResultadoPreRegistroDTO;
import com.dentalbot.dto.gemini.ExtraccionFinancieraDTO;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO;
import com.dentalbot.dto.whatsapp.EventoWhatsAppDTO.TipoEvento;
import com.dentalbot.service.FinanzasDomainService;
import com.dentalbot.service.WhatsAppClientService;
import com.dentalbot.service.cobros.CobroCodiService.ResultadoEnvio;
import com.dentalbot.service.cobros.CobroCodiService.SolicitudBorrador;
import com.dentalbot.service.cobros.WhatsAppCobrosMessenger.Boton;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CobrosAsistenteServiceTest {

    private static final String DOCTOR = "5214420000000";
    private static final String PHONE_ID = "PHONE";

    @Mock GeminiIntencionService gemini;
    @Mock FinanzasDomainService finanzas;
    @Mock CobroCodiService cobroService;
    @Mock CorteCajaCodiService corteService;
    @Mock NotificadorCobrosService notificador;
    @Mock WhatsAppClientService whatsApp;
    @Mock WhatsAppCobrosMessenger messenger;
    @Mock EspecialistaRepository especialistaRepository;
    @Mock TransaccionRepository transaccionRepository;

    CobrosAsistenteService asistente;
    UsuarioAutorizado usuario = new UsuarioAutorizado(1L, 1L, DOCTOR, "Doctor", "DOCTOR", true);

    @BeforeEach
    void setUp() {
        asistente = new CobrosAsistenteService(gemini, finanzas, cobroService, corteService, notificador, whatsApp,
            messenger, especialistaRepository, transaccionRepository, true);
    }

    private static EventoWhatsAppDTO texto(String t) {
        return new EventoWhatsAppDTO("wamid.1", PHONE_ID, DOCTOR, TipoEvento.TEXTO, null, null, t, null);
    }

    private static EventoWhatsAppDTO boton(String id) {
        return new EventoWhatsAppDTO("wamid.2", PHONE_ID, DOCTOR, TipoEvento.BOTON_INTERACTIVO, null, null, null, id);
    }

    @Test
    @DisplayName("\"¿Cuánto llevo hoy?\" se responde sin llamar a Gemini")
    void comandoRapidoSinGemini() {
        when(corteService.mensajeCuantoLlevo(1L, DOCTOR)).thenReturn("llevas X");
        asistente.procesarTexto(texto("¿Cuánto llevo hoy?"), usuario);
        verify(whatsApp).enviarTexto(PHONE_ID, DOCTOR, "llevas X");
        verifyNoInteractions(gemini);
    }

    @Test
    void corteUsaElCorteConCodi() {
        CorteCajaCodiDTO corte = mock(CorteCajaCodiDTO.class);
        when(corte.reporteFormateadoWhatsApp()).thenReturn("corte!");
        when(corteService.calcular(1L, null)).thenReturn(corte);
        asistente.procesarTexto(texto("Corte"), usuario);
        verify(whatsApp).enviarTexto(PHONE_ID, DOCTOR, "corte!");
    }

    @Test
    @DisplayName("COBRAR: pre-registra con CODI, crea borrador con teléfono y manda botón \"Cobrar por CoDi\"")
    void flujoCobrar() {
        String msg = "Consulta finalizada de Juan Pérez, endodoncia de 2500 con el Dr. Roberto, tel 4421234567";
        ItemCobroDTO item = new ItemCobroDTO(TipoMovimiento.INGRESO, "Endodoncia", "Juan Pérez", "Dr. Roberto",
            new BigDecimal("2500.00"), BigDecimal.ZERO, MetodoPago.CODI, "4421234567", null);
        when(gemini.interpretarTexto(eq(msg), anyList()))
            .thenReturn(new InterpretacionMensajeDTO("COBRAR", null, null, null, List.of(item)));
        UUID lote = UUID.randomUUID();
        when(finanzas.crearLotePendiente(eq(1L), eq(DOCTOR), any(ExtraccionFinancieraDTO.class)))
            .thenReturn(new ResultadoPreRegistroDTO(lote, 1, "📋 resumen\n\n¿Confirmas el registro?"));
        Transaccion tx = new Transaccion();
        tx.setId(5L);
        tx.setTipo(TipoMovimiento.INGRESO);
        tx.setMetodoPago(MetodoPago.CODI);
        tx.setMontoBruto(new BigDecimal("2500.00"));
        tx.setPacienteOProveedor("Juan Pérez");
        when(transaccionRepository.findByLoteConfirmacionIdAndClinicaIdAndEstado(lote, 1L, EstadoTransaccion.PENDIENTE))
            .thenReturn(List.of(tx));
        CobroCodi borrador = new CobroCodi();
        borrador.setPaciente("Juan Pérez");
        borrador.setMonto(new BigDecimal("2500.00"));
        borrador.setTelefonoPaciente("4421234567");
        when(cobroService.crearBorradores(eq(1L), eq(lote), eq(DOCTOR), anyList())).thenReturn(List.of(borrador));

        asistente.procesarTexto(texto(msg), usuario);

        ArgumentCaptor<ExtraccionFinancieraDTO> ext = ArgumentCaptor.forClass(ExtraccionFinancieraDTO.class);
        verify(finanzas).crearLotePendiente(eq(1L), eq(DOCTOR), ext.capture());
        assertEquals(MetodoPago.CODI, ext.getValue().movimientos().get(0).metodoPago());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Boton>> botones = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> cuerpo = ArgumentCaptor.forClass(String.class);
        verify(messenger).botones(eq(PHONE_ID), eq(DOCTOR), cuerpo.capture(), botones.capture());
        assertEquals("COBRAR_" + lote, botones.getValue().get(0).id());
        assertEquals("CANCEL_" + lote, botones.getValue().get(1).id());
        assertTrue(cuerpo.getValue().contains("Juan Pérez: $2,500.00 al celular …4567"), cuerpo.getValue());
    }

    @Test
    @DisplayName("Botón COBRAR_: confirma el lote y envía los cobros")
    void botonCobrar() {
        UUID lote = UUID.randomUUID();
        ResultadoEnvio envio = new ResultadoEnvio(new CobroCodi(), true, null, null);
        when(finanzas.confirmarLote(lote, 1L)).thenReturn(1);
        when(cobroService.enviarBorradoresDelLote(lote, 1L)).thenReturn(List.of(envio));

        assertTrue(asistente.procesarBoton(boton("COBRAR_" + lote), usuario));
        verify(notificador).notificarEnvio(PHONE_ID, DOCTOR, envio);
    }

    @Test
    void botonReenviarYMostrarQr() {
        ResultadoEnvio envio = new ResultadoEnvio(new CobroCodi(), true, null, null);
        when(cobroService.reenviar(9L, 1L, null)).thenReturn(envio);
        when(cobroService.reenviar(9L, 1L, com.dentalbot.domain.enums.CanalCobro.QR)).thenReturn(envio);

        assertTrue(asistente.procesarBoton(boton("REENVIAR_9"), usuario));
        assertTrue(asistente.procesarBoton(boton("QR_9"), usuario));
    }

    @Test
    void botonAjenoNoSeAtiende() {
        assertEquals(false, asistente.procesarBoton(boton("CONFIRM_" + UUID.randomUUID()), usuario));
    }

    @Test
    @DisplayName("Emparejar: cada transacción CODI recibe teléfono y anticipo de su movimiento")
    void emparejar() {
        Transaccion a = new Transaccion();
        a.setTipo(TipoMovimiento.INGRESO);
        a.setMetodoPago(MetodoPago.CODI);
        a.setMontoBruto(new BigDecimal("5000.00"));
        a.setPacienteOProveedor("Ana López");
        Transaccion egreso = new Transaccion();
        egreso.setTipo(TipoMovimiento.EGRESO);
        egreso.setMetodoPago(MetodoPago.EFECTIVO);
        ItemCobroDTO itemA = new ItemCobroDTO(TipoMovimiento.INGRESO, "Ortodoncia", "Ana Lopez", null,
            new BigDecimal("5000"), null, MetodoPago.CODI, "4429998888", new BigDecimal("1000"));

        List<SolicitudBorrador> r = CobrosAsistenteService.emparejar(List.of(a, egreso), List.of(itemA));

        assertEquals(1, r.size());
        assertEquals("4429998888", r.get(0).telefonoPaciente());
        assertEquals(new BigDecimal("1000"), r.get(0).monto());
    }

    @Test
    @DisplayName("Gemini: se lee la respuesta JSON aunque venga envuelta en ```json")
    void parseoDeGemini() throws Exception {
        GeminiIntencionService g = new GeminiIntencionService(null, null, new ObjectMapper());
        String json = "```json\\n{\\\"intencion\\\":\\\"REENVIAR\\\",\\\"paciente\\\":\\\"Juan Pérez\\\",\\\"movimientos\\\":[]}\\n```";
        String respuesta = "{\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"" + json + "\"}]}}]}";

        InterpretacionMensajeDTO i = g.parsear(respuesta);

        assertEquals(InterpretacionMensajeDTO.Intencion.REENVIAR, i.intencionEnum());
        assertEquals("Juan Pérez", i.paciente());
        assertNull(i.monto());
    }
}
