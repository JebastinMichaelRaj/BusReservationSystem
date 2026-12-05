package com.busres.web;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Maps (method, path pattern) to an action. */
final class Router {
    @FunctionalInterface
    interface Action {
        Object handle(Request request) throws Exception;
    }

    record Route(String method, Pattern pattern, boolean admin, Action action) {
    }

    record Match(Route route, Matcher matcher) {
    }

    private final List<Route> routes = new ArrayList<>();

    void get(String path, Action action) {
        add("GET", path, action);
    }

    void post(String path, Action action) {
        add("POST", path, action);
    }

    void put(String path, Action action) {
        add("PUT", path, action);
    }

    void delete(String path, Action action) {
        add("DELETE", path, action);
    }

    private void add(String method, String path, Action action) {
        // Every path under /api/admin/ requires authentication; no route can forget to ask for it.
        routes.add(new Route(method, Pattern.compile(path), path.startsWith("/api/admin/"), action));
    }

    Match find(String method, String path) {
        for (Route route : routes) {
            Matcher matcher = route.pattern().matcher(path);
            if (route.method().equals(method) && matcher.matches()) {
                return new Match(route, matcher);
            }
        }
        return null;
    }
}
