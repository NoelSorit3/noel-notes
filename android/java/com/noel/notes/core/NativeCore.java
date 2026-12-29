package com.noel.notes.core;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * Ponte para o núcleo Rust (libnoel_core.so).
 * Toda a lógica — modelo, persistência, busca, calendário, estatísticas, backup —
 * mora no núcleo; aqui só há conversão de JSON.
 */
public final class NativeCore {

    static {
        System.loadLibrary("noel_core");
    }

    private static native String nativeInit(String dir);

    private static native String nativeCall(String method, String argsJson);

    private static volatile boolean ready = false;

    private NativeCore() {
    }

    public static final class CoreError extends Exception {
        public final String code;

        public CoreError(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    /** Inicializa o armazenamento no diretório privado do app. */
    public static JSONObject init(Context context) throws CoreError {
        String out;
        try {
            out = nativeInit(context.getFilesDir().getAbsolutePath());
        } catch (Throwable t) {
            throw new CoreError("native", "falha ao carregar o núcleo nativo: " + t.getMessage());
        }
        JSONObject o = parse(out);
        if (!o.optBoolean("ok", false)) {
            throw new CoreError(o.optString("code", "init_failed"),
                    o.optString("error", "não foi possível iniciar o armazenamento"));
        }
        ready = true;
        return o;
    }

    /** Chamada crua: nunca lança; devolve sempre um objeto JSON com "ok". */
    public static JSONObject call(String method, JSONObject args) {
        if (!ready) {
            return failure("not_initialized", "núcleo não inicializado");
        }
        try {
            String out = nativeCall(method, args == null ? "{}" : args.toString());
            return parse(out);
        } catch (Throwable t) {
            return failure("native", "falha no núcleo: " + t.getMessage());
        }
    }

    /** Chamada que lança CoreError quando o núcleo responde "ok": false. */
    public static JSONObject ok(String method, JSONObject args) throws CoreError {
        JSONObject o = call(method, args);
        if (!o.optBoolean("ok", false)) {
            throw new CoreError(o.optString("code", "error"),
                    o.optString("error", "operação não concluída"));
        }
        return o;
    }

    /** Monta um objeto JSON a partir de pares chave/valor. */
    public static JSONObject obj(Object... kv) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i + 1 < kv.length; i += 2) {
                Object v = kv[i + 1];
                o.put((String) kv[i], v == null ? JSONObject.NULL : v);
            }
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
        return o;
    }

    private static JSONObject parse(String s) {
        if (s == null) {
            return failure("null_response", "resposta vazia do núcleo");
        }
        try {
            return new JSONObject(s);
        } catch (JSONException e) {
            return failure("bad_response", "resposta inválida do núcleo");
        }
    }

    private static JSONObject failure(String code, String msg) {
        JSONObject o = new JSONObject();
        try {
            o.put("ok", false);
            o.put("code", code);
            o.put("error", msg == null ? "erro" : msg);
        } catch (JSONException ignored) {
        }
        return o;
    }
}
