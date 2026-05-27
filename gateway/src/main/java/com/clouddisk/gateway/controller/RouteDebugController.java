package com.clouddisk.gateway.controller;

import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.route.RouteLocator;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class RouteDebugController {

    private final RouteLocator routeLocator;

    public RouteDebugController(RouteLocator routeLocator) {
        this.routeLocator = routeLocator;
    }

    @GetMapping("/debug/routes")
    public Mono<List<Map<String, Object>>> getRoutes() {
        return routeLocator.getRoutes()
                .collectList()
                .map(routes -> {
                    List<Map<String, Object>> result = new ArrayList<>();
                    for (Route route : routes) {
                        Map<String, Object> map = new LinkedHashMap<>();
                        map.put("id", route.getId());
                        map.put("order", route.getOrder());
                        map.put("uri", route.getUri().toString());
                        result.add(map);
                    }
                    return result;
                });
    }
}
