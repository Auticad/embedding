package it.embedding.common;

import java.util.ArrayList;
import java.util.List;

/** Conversioni tra float[] e la rappresentazione testuale di pgvector. */
public final class Vectors {

    private Vectors() {
    }

    /** Formato pgvector: [0.1,0.2,...] (da usare con il cast ::vector). */
    public static String toLiteral(float[] v) {
        StringBuilder sb = new StringBuilder(v.length * 10 + 2).append('[');
        for (int i = 0; i < v.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(v[i]);
        }
        return sb.append(']').toString();
    }

    public static float[] parse(String literal) {
        String s = literal.trim();
        if (s.startsWith("[")) {
            s = s.substring(1);
        }
        if (s.endsWith("]")) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.isEmpty()) {
            return new float[0];
        }
        String[] parts = s.split(",");
        float[] out = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = Float.parseFloat(parts[i]);
        }
        return out;
    }

    public static float[] normalize(float[] v) {
        double n = norm(v);
        if (n == 0) {
            return v;
        }
        float[] out = new float[v.length];
        for (int i = 0; i < v.length; i++) {
            out[i] = (float) (v[i] / n);
        }
        return out;
    }

    public static double norm(float[] v) {
        double s = 0;
        for (float x : v) {
            s += (double) x * x;
        }
        return Math.sqrt(s);
    }

    public static double dot(float[] a, float[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) {
            s += (double) a[i] * b[i];
        }
        return s;
    }

    public static List<Float> head(float[] v, int n) {
        List<Float> out = new ArrayList<>();
        for (int i = 0; i < Math.min(n, v.length); i++) {
            out.add(v[i]);
        }
        return out;
    }
}
