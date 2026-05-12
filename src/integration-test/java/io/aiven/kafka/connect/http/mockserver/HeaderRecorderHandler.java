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

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

public class HeaderRecorderHandler implements MockHttpHandler {

    private final List<Map<String, String>> recorderHeaders = new CopyOnWriteArrayList<>();

    @Override
    public boolean handleRequest(final HttpServletRequest request, final HttpServletResponse response)
        throws IOException, ServletException {
        final Map<String, String> requestHeaders = new HashMap<>();
        request.getHeaderNames().asIterator().forEachRemaining(h -> requestHeaders.put(h, request.getHeader(h)));
        recorderHeaders.add(requestHeaders);
        response.setStatus(HttpServletResponse.SC_OK);
        return true;
    }

    public List<Map<String, String>> recorderHeaders() {
        return List.copyOf(recorderHeaders);
    }
}
