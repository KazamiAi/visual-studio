package cn.starport;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
class LoopbackFilter extends OncePerRequestFilter {
    private static final Set<String> HOSTS = Set.of("127.0.0.1", "localhost", "[::1]", "::1");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
        throws IOException, ServletException {
        if (!HOSTS.contains(request.getServerName().toLowerCase(java.util.Locale.ROOT))) {
            response.sendError(403);
            return;
        }
        if (request.getRequestURI().startsWith("/api/") && !Set.of("GET", "HEAD", "OPTIONS").contains(request.getMethod())
            && !"studio".equals(request.getHeader("X-Starport"))) {
            response.sendError(403);
            return;
        }
        chain.doFilter(request, response);
    }
}
