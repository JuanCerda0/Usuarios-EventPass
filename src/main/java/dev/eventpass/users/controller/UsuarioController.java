package dev.eventpass.users.controller;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import dev.eventpass.users.dto.ActualizarPerfilRequest;
import dev.eventpass.users.dto.RegistrarUsuarioRequest;
import dev.eventpass.users.dto.CrearStaffRequest;
import dev.eventpass.users.dto.UsuarioResponse;
import dev.eventpass.users.security.UsuarioAutenticado;
import dev.eventpass.users.service.UsuarioService;
import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/usuarios")
public class UsuarioController {

    private final UsuarioService usuarioService;

    @Autowired
    public UsuarioController(UsuarioService usuarioService) {
        this.usuarioService = usuarioService;
    }

    @PostMapping
    public ResponseEntity<UsuarioResponse> registrar(@Valid @RequestBody RegistrarUsuarioRequest solicitud) {
        UsuarioResponse usuario = usuarioService.registrarComprador(solicitud);
        return ResponseEntity.status(HttpStatus.CREATED).body(usuario);
    }

    @PostMapping("/staff")
    public ResponseEntity<UsuarioResponse> registrarStaff(
        @Valid @RequestBody CrearStaffRequest solicitud,
        @RequestHeader(name = "X-Staff-Provision-Key", required = false) String claveProvisional
    ) {
        UsuarioResponse usuario = usuarioService.registrarStaff(solicitud, claveProvisional);
        return ResponseEntity.status(HttpStatus.CREATED).body(usuario);
    }

    @GetMapping("/me")
    public ResponseEntity<UsuarioResponse> obtenerPerfilActual(
        @AuthenticationPrincipal UsuarioAutenticado usuarioAutenticado
    ) {
        return ResponseEntity.ok(usuarioService.obtenerPerfilActual(usuarioAutenticado));
    }

    @PatchMapping("/me")
    public ResponseEntity<UsuarioResponse> actualizarPerfilActual(
        @AuthenticationPrincipal UsuarioAutenticado usuarioAutenticado,
        @Valid @RequestBody ActualizarPerfilRequest solicitud
    ) {
        return ResponseEntity.ok(usuarioService.actualizarPerfilActual(usuarioAutenticado, solicitud));
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> desactivarPerfilActual(
        @AuthenticationPrincipal UsuarioAutenticado usuarioAutenticado
    ) {
        usuarioService.desactivarPerfilActual(usuarioAutenticado);
        return ResponseEntity.noContent().build();
    }
}
