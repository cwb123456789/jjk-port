package com.jujutsuenhancement.client.bedrock;

import java.util.HashMap;
import java.util.Map;

/**
 * The small Molang the animation controllers of the player use for their transitions and animation weights: numbers, {@code query.x} /
 * {@code q.x}, {@code query.property('property:x')}, {@code ! - && || == != < > <= >=} and parentheses. Anything else reads as 0.
 */
public final class Cond {
    public interface Env {
        double query(String name);

        double property(String name);
    }

    public interface Node {
        double eval(Env env);
    }

    private static final Map<String, Node> CACHE = new HashMap<>();

    private final String s;
    private int i;

    private Cond(String s) {
        this.s = s;
    }

    public static synchronized Node compile(String src) {
        return CACHE.computeIfAbsent(src, k -> {
            try {
                Cond c = new Cond(k);
                Node n = c.or();
                return n;
            } catch (RuntimeException e) {
                return env -> 0;
            }
        });
    }

    private void ws() {
        while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
    }

    private boolean eat(String t) {
        ws();
        if (s.startsWith(t, i)) {
            i += t.length();
            return true;
        }
        return false;
    }

    private Node or() {
        Node a = and();
        while (eat("||")) {
            Node l = a, r = and();
            a = env -> l.eval(env) != 0 || r.eval(env) != 0 ? 1 : 0;
        }
        return a;
    }

    private Node and() {
        Node a = cmp();
        while (eat("&&")) {
            Node l = a, r = cmp();
            a = env -> l.eval(env) != 0 && r.eval(env) != 0 ? 1 : 0;
        }
        return a;
    }

    private Node cmp() {
        Node a = unary();
        ws();
        for (String op : new String[] {"==", "!=", "<=", ">=", "<", ">"}) {
            if (s.startsWith(op, i)) {
                i += op.length();
                Node l = a, r = unary();
                return switch (op) {
                    case "==" -> env -> l.eval(env) == r.eval(env) ? 1 : 0;
                    case "!=" -> env -> l.eval(env) != r.eval(env) ? 1 : 0;
                    case "<=" -> env -> l.eval(env) <= r.eval(env) ? 1 : 0;
                    case ">=" -> env -> l.eval(env) >= r.eval(env) ? 1 : 0;
                    case "<" -> env -> l.eval(env) < r.eval(env) ? 1 : 0;
                    default -> env -> l.eval(env) > r.eval(env) ? 1 : 0;
                };
            }
        }
        return a;
    }

    private Node unary() {
        ws();
        if (i < s.length() && s.charAt(i) == '!' && !s.startsWith("!=", i)) {
            i++;
            Node n = unary();
            return env -> n.eval(env) == 0 ? 1 : 0;
        }
        if (i < s.length() && s.charAt(i) == '-') {
            i++;
            Node n = unary();
            return env -> -n.eval(env);
        }
        return primary();
    }

    private Node primary() {
        ws();
        if (eat("(")) {
            Node n = or();
            eat(")");
            return n;
        }
        int st = i;
        if (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) {
            while (i < s.length() && (Character.isDigit(s.charAt(i)) || s.charAt(i) == '.')) i++;
            double v = Double.parseDouble(s.substring(st, i));
            return env -> v;
        }
        while (i < s.length() && (Character.isLetterOrDigit(s.charAt(i)) || s.charAt(i) == '_' || s.charAt(i) == '.')) i++;
        String id = s.substring(st, i).toLowerCase(java.util.Locale.ROOT);
        if (id.isEmpty()) throw new IllegalArgumentException("molang: " + s);
        if (eat("(")) {
            ws();
            int q = s.indexOf('\'', i);
            String arg = "";
            if (q >= 0) {
                int e = s.indexOf('\'', q + 1);
                arg = s.substring(q + 1, e);
                i = e + 1;
            }
            eat(")");
            final String a = arg;
            if (id.endsWith(".property")) return env -> env.property(a);
            return env -> 0;
        }
        String name = id.startsWith("query.") ? id.substring(6) : id.startsWith("q.") ? id.substring(2) : id;
        return env -> env.query(name);
    }
}
