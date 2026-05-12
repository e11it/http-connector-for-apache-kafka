/*
 * Copyright 2019 Aiven Oy and http-connector-for-apache-kafka project contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.aiven.kafka.connect.http.mockserver;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.jetty.ee10.servlet.FilterHolder;
import org.eclipse.jetty.ee10.servlet.ServletContextHandler;
import org.eclipse.jetty.http.HttpHeader;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;

public final class MockServer {
    private final Server jettyServer = new Server(0);

    private final ServletContextHandler context;

    private final List<MockHttpHandler> staticHandlers;

    private final CopyOnWriteArrayList<MockHttpHandler> extraHandlers = new CopyOnWriteArrayList<>();

    public MockServer(final String expectedTarget,
                      final String expectedAuthorizationHeader,
                      final String expectedContentTypeHeader) {
        this.staticHandlers = List.of(
            new ExpectedAuthorizationHandler(expectedAuthorizationHeader),
            new ExpectedTargetHandler(expectedTarget),
            new ExpectedContentTypeHandler(expectedContentTypeHeader)
        );
        this.context = createContext();
        jettyServer.setHandler(context);
    }

    public MockServer(final String expectedTarget,
                      final String expectedContentTypeHeader) {
        this.staticHandlers = List.of(
            new ExpectedTargetHandler(expectedTarget),
            new ExpectedContentTypeHandler(expectedContentTypeHeader)
        );
        this.context = createContext();
        jettyServer.setHandler(context);
    }

    private ServletContextHandler createContext() {
        final ServletContextHandler ctx = new ServletContextHandler(ServletContextHandler.NO_SESSIONS);
        ctx.setContextPath("/");
        ctx.addFilter(
            new FilterHolder(new ChainFilter()),
            "/*",
            EnumSet.of(DispatcherType.REQUEST)
        );
        return ctx;
    }

    public void addHandler(final MockHttpHandler handler) {
        extraHandlers.add(handler);
    }

    public void start() {
        try {
            jettyServer.start();
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }
    }

    public int localPort() {
        return ((ServerConnector) jettyServer.getConnectors()[0]).getLocalPort();
    }

    public void stop() {
        try {
            jettyServer.stop();
        } catch (final Exception e) {
            throw new RuntimeException(e);
        }
    }

    private final class ChainFilter implements Filter {
        @Override
        public void doFilter(final ServletRequest request,
                             final ServletResponse response,
                             final FilterChain chain) throws IOException, ServletException {
            final HttpServletRequest req = (HttpServletRequest) request;
            final HttpServletResponse res = (HttpServletResponse) response;
            for (final MockHttpHandler h : staticHandlers) {
                if (h.handleRequest(req, res)) {
                    return;
                }
            }
            for (final MockHttpHandler h : extraHandlers) {
                if (h.handleRequest(req, res)) {
                    return;
                }
            }
            chain.doFilter(request, response);
        }
    }

    private static final class ExpectedAuthorizationHandler implements MockHttpHandler {
        private final String expectedAuthorizationHeader;

        private ExpectedAuthorizationHandler(final String expectedAuthorizationHeader) {
            this.expectedAuthorizationHeader = expectedAuthorizationHeader;
        }

        @Override
        public boolean handleRequest(final HttpServletRequest request, final HttpServletResponse response)
            throws IOException {
            final String authorization = request.getHeader(HttpHeader.AUTHORIZATION.asString());
            if (!expectedAuthorizationHeader.equals(authorization)) {
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return true;
            }
            return false;
        }
    }

    private static final class ExpectedTargetHandler implements MockHttpHandler {
        private final String expectedTarget;

        private ExpectedTargetHandler(final String expectedTarget) {
            this.expectedTarget = expectedTarget;
        }

        @Override
        public boolean handleRequest(final HttpServletRequest request, final HttpServletResponse response)
            throws IOException {
            if (!expectedTarget.equals(request.getRequestURI())) {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                return true;
            }
            return false;
        }
    }

    private static final class ExpectedContentTypeHandler implements MockHttpHandler {
        private final String expectedContentTypeHeader;

        private ExpectedContentTypeHandler(final String expectedContentTypeHeader) {
            this.expectedContentTypeHeader = expectedContentTypeHeader;
        }

        @Override
        public boolean handleRequest(final HttpServletRequest request, final HttpServletResponse response)
            throws IOException {
            final String contentType = request.getHeader(HttpHeader.CONTENT_TYPE.asString());
            if (!expectedContentTypeHeader.equalsIgnoreCase(contentType)) {
                response.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                return true;
            }
            return false;
        }
    }
}
