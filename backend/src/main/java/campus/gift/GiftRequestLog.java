package campus.gift;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerMapping;

@Component
class GiftRequestLog extends OncePerRequestFilter {
  static final String OPERATION = GiftRequestLog.class.getName() + ".operation";
  private static final Logger LOG = LoggerFactory.getLogger(GiftRequestLog.class);

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    return !request.getRequestURI().startsWith(request.getContextPath() + "/api/v1/");
  }

  @Override
  protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws IOException, ServletException {
    long start = System.nanoTime();
    String trace = UUID.randomUUID().toString();
    response.setHeader("X-Request-Id", trace);
    int status = 500;
    try {
      chain.doFilter(request, response);
      status = response.getStatus();
    } finally {
      // Only server-defined operations or routing templates. Never log raw URLs, headers or request bodies.
      Object op = request.getAttribute(OPERATION);
      if (op == null) {
        Object route = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        op = route == null ? "unmatched" : "GET".equals(request.getMethod()) ? route : "write:" + route;
      }
      LOG.info("request={} operation={} status={} elapsedMs={}", trace, op, status,
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
    }
  }
}
