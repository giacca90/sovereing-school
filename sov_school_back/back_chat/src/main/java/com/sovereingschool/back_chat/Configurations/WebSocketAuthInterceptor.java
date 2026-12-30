package com.sovereingschool.back_chat.Configurations;

import java.util.Collection;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import com.sovereingschool.back_common.Utils.JwtUtil;

@Component
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private final JwtUtil jwtUtil;
    private final Logger logger = LoggerFactory.getLogger(WebSocketAuthInterceptor.class);

    public WebSocketAuthInterceptor(JwtUtil jwtUtil) {
        this.jwtUtil = jwtUtil;
    }

    @Override
    public void afterSendCompletion(
            Message<?> message,
            MessageChannel channel,
            boolean sent,
            Exception ex) {
        if (ex != null) {
            logger.error("WebSocketAuthInterceptor: {}", ex.getMessage());
        }
        SecurityContextHolder.clearContext();
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            accessor = StompHeaderAccessor.wrap(message);
        }

        StompCommand command = accessor.getCommand();

        if (command == StompCommand.CONNECT) {
            Map<String, Object> sessionAttrs = accessor.getSessionAttributes();
            String token = (sessionAttrs != null) ? (String) sessionAttrs.get("token") : null;

            if (token == null || token.isBlank()) {
                SecurityContextHolder.clearContext();
                logger.error("No hay token en sessionAttributes");
                throw new MessagingException("Falta token en sessionAttributes");
            }

            try {
                Long idUsuario = jwtUtil.getIdUsuario(token);
                if (idUsuario == null) {
                    SecurityContextHolder.clearContext();
                    throw new MessagingException("Token inválido: idUsuario nulo");
                }

                Authentication auth = jwtUtil.createAuthenticationFromToken(token);
                String userIdName = idUsuario.toString();

                Authentication wsAuth = new Authentication() {
                    @Override
                    public Collection<? extends GrantedAuthority> getAuthorities() {
                        return auth.getAuthorities();
                    }

                    @Override
                    public Object getCredentials() {
                        return auth.getCredentials();
                    }

                    @Override
                    public Object getDetails() {
                        return idUsuario;
                    }

                    @Override
                    public String getName() {
                        return userIdName;
                    }

                    @Override
                    public Object getPrincipal() {
                        return auth.getPrincipal();
                    }

                    @Override
                    public boolean isAuthenticated() {
                        return auth.isAuthenticated();
                    }

                    @Override
                    public void setAuthenticated(boolean isAuthenticated) throws IllegalArgumentException {
                        auth.setAuthenticated(isAuthenticated);
                    }
                };

                accessor.setUser(wsAuth);
                accessor.setLeaveMutable(true);
                SecurityContextHolder.getContext().setAuthentication(wsAuth);

                logger.debug("STOMP CONNECT user principal set to idUsuario={}", userIdName);

                if (accessor.isMutable()) {
                    return message;
                }
                return MessageBuilder.createMessage(message.getPayload(), accessor.getMessageHeaders());
            } catch (AuthenticationException ex) {
                SecurityContextHolder.clearContext();
                logger.error("Error en el token de acceso: {}", ex.getMessage());
                throw new MessagingException("Token inválido: " + ex.getMessage(), ex);
            }
        }

        if (command == StompCommand.DISCONNECT || command == null) {
            if (accessor.getUser() instanceof Authentication auth) {
                SecurityContextHolder.getContext().setAuthentication(auth);
            }
            return message;
        }

        if (accessor.getUser() instanceof Authentication auth) {
            SecurityContextHolder.getContext().setAuthentication(auth);
            return message;
        }

        throw new MessagingException("No hay autenticación en el WebSocket");
    }
}
