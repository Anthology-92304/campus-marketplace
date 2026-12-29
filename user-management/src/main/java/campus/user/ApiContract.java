package campus.user;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.util.*;
import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import org.springframework.core.MethodParameter;
import org.springframework.http.*;
import org.springframework.http.server.*;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.mvc.method.annotation.ResponseBodyAdvice;
import org.springframework.web.util.ContentCachingResponseWrapper;

@RestControllerAdvice(basePackages="campus.user")
class Envelope implements ResponseBodyAdvice<Object> {
    record Reply(Object code, String msg, Object data) {}

    public boolean supports(MethodParameter type, Class converter) { return true; }

    public Object beforeBodyWrite(Object body, MethodParameter type, MediaType media, Class converter,
                                  ServerHttpRequest request, ServerHttpResponse response) {
        int status=((ServletServerHttpResponse)response).getServletResponse().getStatus();
        if (status<400) return new Reply(0,"OK",body);
        String message=body instanceof Map<?,?> fields ? Objects.toString(fields.get("message"),"请求失败") : "请求失败";
        return new Reply("USER_"+status,message,null);
    }
}

/** Keep a bounded, short-lived retry window on the single course server. */
@Component
class ApiContract extends OncePerRequestFilter {
    private record Result(String fingerprint, byte[] response, long expiry) {}
    private final Map<String,Result> recent = Collections.synchronizedMap(new LinkedHashMap<>() {
        protected boolean removeEldestEntry(Map.Entry<String,Result> entry) { return size()>2048; }
    });
    private final Object[] locks = new Object[128];
    private final ObjectMapper mapper;

    ApiContract(ObjectMapper mapper) {
        this.mapper=mapper;
        Arrays.setAll(locks, i->new Object());
    }

    private void fail(HttpServletResponse res, int status, String message) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        mapper.writeValue(res.getOutputStream(),new Envelope.Reply("USER_"+status,message,null));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
            throws IOException,ServletException {
        if (!req.getRequestURI().startsWith("/api/v1/")) {
            chain.doFilter(req,res);
            return;
        }
        res.setHeader("X-Request-Id",UUID.randomUUID().toString());
        res.setHeader("Cache-Control","no-store");
        if (Set.of("GET","HEAD","OPTIONS").contains(req.getMethod())) {
            chain.doFilter(req,res);
            return;
        }
        String key=req.getHeader("Idempotency-Key");
        if (key==null || !key.matches("[a-zA-Z0-9._:-]{8,128}")) {
            fail(res,400,"请提供有效的 Idempotency-Key");
            return;
        }
        String id=Support.hash(req.getHeader("Authorization")+"|"+req.getHeader("X-Recovery-Ticket")+"|"+key);
        String fingerprint;
        String route=req.getMethod()+" "+req.getRequestURI()+"?"+req.getQueryString();
        if (Objects.toString(req.getContentType(),"").startsWith("multipart/")) {
            StringBuilder parts=new StringBuilder(route);
            for (Part part:req.getParts()) {
                try (var stream=part.getInputStream()) {
                    parts.append('|').append(part.getName()).append(':').append(digest(stream.readAllBytes()));
                }
            }
            fingerprint=Support.hash(parts.toString());
        } else {
            byte[] payload=req.getInputStream().readNBytes(65537);
            if (payload.length>65536) {
                fail(res,413,"请求内容过长");
                return;
            }
            fingerprint=Support.hash(route+"|"+digest(payload));
            req=new JsonRequest(req,payload);
        }
        synchronized (locks[id.hashCode() & 127]) {
            var hit=recent.get(id);
            if (hit!=null && hit.expiry()>System.currentTimeMillis()) {
                if (!hit.fingerprint().equals(fingerprint)) {
                    fail(res,409,"同一请求编号不能用于不同操作");
                    return;
                }
                res.setContentType("application/json");
                res.getOutputStream().write(hit.response());
                return;
            }
            var buffer=new ContentCachingResponseWrapper(res);
            chain.doFilter(req,buffer);
            if (buffer.getStatus()==200)
                recent.put(id,new Result(fingerprint,buffer.getContentAsByteArray(),System.currentTimeMillis()+120000));
            buffer.copyBodyToResponse();
        }
    }

    private String digest(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private static class JsonRequest extends HttpServletRequestWrapper {
        private final byte[] bytes;
        JsonRequest(HttpServletRequest original,byte[] bytes) {
            super(original);
            this.bytes=bytes;
        }
        @Override public ServletInputStream getInputStream() {
            var stream=new ByteArrayInputStream(bytes);
            return new ServletInputStream() {
                public boolean isReady() { return true; }
                public boolean isFinished() { return stream.available()==0; }
                public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException(); }
                public int read() { return stream.read(); }
                public int read(byte[] b,int start,int length) { return stream.read(b,start,length); }
            };
        }
    }
}
