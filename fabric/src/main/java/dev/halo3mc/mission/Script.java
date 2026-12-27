package dev.halo3mc.mission;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The scripts of one of Halo's levels as Bungie wrote them, taken apart into what they say. */
public final class Script {
    /** A number, a word or a list of those. */
    static final class Node {
        /** Its place in the text, by which it is found again when a world is opened. */
        final int id;
        /** What it says when it is no list. */
        final String word;
        /** The number, or whether something is so, when it says that; else null. */
        final Object value;
        /** Null when it is no list. */
        final List<Node> all;

        private Node(int id, String word, boolean quoted, List<Node> all) {
            this.id = id;
            this.word = word;
            this.all = all;
            value = word == null ? null : quoted ? word : said(word);
        }

        /** The word a list begins with, or an empty one. */
        String head() {
            return all == null || all.isEmpty() || all.getFirst().word == null ? "" : all.getFirst().word;
        }

        private static Object said(String word) {
            if (word.equals("true") || word.equals("on")) {
                return true;
            }
            if (word.equals("false") || word.equals("off")) {
                return false;
            }
            char c = word.charAt(0);
            if (c >= '0' && c <= '9' || (c == '-' || c == '.') && word.length() > 1) {
                try {
                    return Double.valueOf(word);
                } catch (NumberFormatException e) {
                    return null;
                }
            }
            return null;
        }
    }

    enum Kind { STARTUP, DORMANT, CONTINUOUS, STATIC, COMMAND_SCRIPT, STUB }

    /** One of them. @param takes what it is told, by name */
    record One(String name, Kind kind, List<String> takes, List<Node> body) {
    }

    final Map<String, One> all = new LinkedHashMap<>();
    /** What is known everywhere, and what it is to begin with. */
    final Map<String, Node> globals = new LinkedHashMap<>();
    final Map<Integer, Node> nodes = new HashMap<>();
    /** Another when the text is another. */
    final int version;

    private final String text;
    private int at;
    private int next;

    Script(String text) {
        this.text = text;
        version = text.hashCode();
        for (Node n = node(); n != null; n = node()) {
            read(n);
        }
    }

    /** One thing by itself, such as when somebody has to do something. */
    Node expression(String text) {
        Script own = new Script(text, next);
        Node n = own.node();
        next = own.next;
        nodes.putAll(own.nodes);
        return n;
    }

    private Script(String text, int next) {
        this.text = text;
        this.next = next;
        version = 0;
    }

    private void read(Node n) {
        if (n.head().equals("global") && n.all.size() > 3) {
            globals.put(n.all.get(2).word, n.all.get(3));
        } else if (n.head().equals("script") && n.all.size() > 2) {
            Kind kind = Kind.valueOf(n.all.get(1).word.toUpperCase(java.util.Locale.ROOT));
            // Those that hand something back say what kind of thing first.
            int name = kind == Kind.STATIC || kind == Kind.STUB ? 3 : 2;
            Node called = n.all.get(name);
            List<String> takes = new ArrayList<>();
            for (int i = 1; called.all != null && i < called.all.size(); i++) {
                takes.add(called.all.get(i).all.get(1).word);
            }
            String own = called.all == null ? called.word : called.head();
            // One that is only a stand-in gives way to the real one.
            if (kind != Kind.STUB || !all.containsKey(own)) {
                all.put(own, new One(own, kind, takes, List.copyOf(n.all.subList(name + 1, n.all.size()))));
            }
        }
    }

    private Node node() {
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        if (at >= text.length()) {
            return null;
        }
        int id = next++;
        char c = text.charAt(at);
        Node made;
        if (c == '(') {
            at++;
            List<Node> in = new ArrayList<>();
            for (Node n = node(); n != null; n = node()) {
                in.add(n);
            }
            made = new Node(id, null, false, List.copyOf(in));
        } else if (c == ')') {
            at++;
            next--;
            return null;
        } else if (c == '"') {
            int end = text.indexOf('"', at + 1);
            end = end < 0 ? text.length() : end;
            made = new Node(id, text.substring(at + 1, end), true, null);
            at = end + 1;
        } else {
            int from = at;
            while (at < text.length() && !Character.isWhitespace(text.charAt(at)) && "()\"".indexOf(text.charAt(at)) < 0) {
                at++;
            }
            made = new Node(id, text.substring(from, at), false, null);
        }
        nodes.put(id, made);
        return made;
    }
}
