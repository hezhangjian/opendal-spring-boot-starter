/*
 * Copyright 2026 opendal-contrib authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package io.github.opendal.spring.boot.resource;

import io.github.opendal.spring.boot.autoconfigure.OpenDALProperties;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import org.apache.opendal.Metadata;
import org.apache.opendal.OpenDALException;
import org.apache.opendal.Operator;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.WritableResource;
import org.springframework.lang.Nullable;
import org.springframework.util.StringUtils;

/**
 * Spring {@link Resource} and {@link WritableResource} implementation backed by an
 * Apache OpenDAL {@link Operator}.
 */
public class OpenDALResource extends AbstractResource implements WritableResource {

    public static final String DEFAULT_PROTOCOL = "opendal";

    private final Operator operator;
    private final String path;

    @Nullable
    private final String operatorName;

    /**
     * Creates a resource backed by the default OpenDAL {@link Operator}.
     *
     * @param operator backing OpenDAL operator
     * @param path object path relative to the operator root
     */
    public OpenDALResource(Operator operator, String path) {
        this(operator, path, null);
    }

    /**
     * Creates a resource backed by an OpenDAL {@link Operator}.
     *
     * @param operator backing OpenDAL operator
     * @param path object path relative to the operator root
     * @param operatorName optional logical operator name used in the resource URI
     *                     ({@code opendal+<name>://...}); {@code null} uses {@code opendal://...}
     */
    public OpenDALResource(Operator operator, String path, @Nullable String operatorName) {
        this.operator = Objects.requireNonNull(operator, "operator");
        this.path = normalizePath(Objects.requireNonNull(path, "path"));
        if (StringUtils.hasText(operatorName)) {
            OpenDALProperties.validateOperatorName(operatorName);
            this.operatorName = operatorName;
        } else {
            this.operatorName = null;
        }
    }

    /**
     * Returns the backing OpenDAL {@link Operator}.
     */
    public Operator getOperator() {
        return operator;
    }

    /**
     * Returns the normalized OpenDAL path relative to the operator root.
     */
    public String getPath() {
        return path;
    }

    /**
     * Returns the logical operator name, or {@code null} when backed by the default operator.
     */
    @Nullable
    public String getOperatorName() {
        return operatorName;
    }

    /**
     * Returns the OpenDAL {@link Metadata} for this resource.
     *
     * @throws IOException if the resource does not exist or cannot be inspected
     */
    public Metadata getMetadata() throws IOException {
        return statMetadata();
    }

    @Override
    public boolean exists() {
        try {
            operator.stat(path);
            return true;
        } catch (OpenDALException ex) {
            if (ex.getCode() == OpenDALException.Code.NotFound) {
                return false;
            }
            throw ex;
        }
    }

    @Override
    public boolean isReadable() {
        if (!operator.info.getCapability().isRead()) {
            return false;
        }
        try {
            return operator.stat(path).isFile();
        } catch (OpenDALException ex) {
            if (ex.getCode() == OpenDALException.Code.NotFound) {
                return false;
            }
            throw ex;
        }
    }

    @Override
    public boolean isWritable() {
        return operator.info.getCapability().isWrite() && !path.isEmpty() && !path.endsWith("/");
    }

    @Override
    public long contentLength() throws IOException {
        return statMetadata().getContentLength();
    }

    @Override
    public long lastModified() throws IOException {
        Instant lastModified = statMetadata().getLastModified();
        return lastModified != null ? lastModified.toEpochMilli() : 0L;
    }

    @Override
    public InputStream getInputStream() throws IOException {
        Metadata metadata = statMetadata();
        if (metadata.isDir()) {
            throw new FileNotFoundException(getDescription() + " is a directory and cannot be opened as a stream");
        }
        try {
            return operator.createInputStream(path);
        } catch (OpenDALException ex) {
            throw translateException("Failed to open InputStream for " + getDescription(), ex);
        }
    }

    @Override
    public OutputStream getOutputStream() throws IOException {
        if (path.isEmpty() || path.endsWith("/")) {
            throw new IOException("Cannot open OutputStream for directory or empty path: " + getDescription());
        }
        try {
            return operator.createOutputStream(path);
        } catch (OpenDALException ex) {
            throw translateException("Failed to open OutputStream for " + getDescription(), ex);
        }
    }

    @Override
    public Resource createRelative(String relativePath) {
        Objects.requireNonNull(relativePath, "relativePath");
        String applied = StringUtils.applyRelativePath(path, relativePath);
        return new OpenDALResource(operator, applied, operatorName);
    }

    @Override
    @Nullable
    public String getFilename() {
        if (path.isEmpty() || path.endsWith("/")) {
            return null;
        }
        return StringUtils.getFilename(path);
    }

    @Override
    public URI getURI() throws IOException {
        String scheme = getScheme();
        try {
            if (path.isEmpty()) {
                return new URI(scheme, "", "/", null);
            }
            // Use the multi-arg URI constructor to percent-encode spaces and non-ASCII characters.
            String raw = new URI(scheme, "", "/" + path, null).toASCIIString();
            String tripleSlashPrefix = scheme + ":///";
            String encodedPath = raw.substring(tripleSlashPrefix.length());
            return URI.create(scheme + "://" + encodedPath);
        } catch (URISyntaxException | IllegalArgumentException ex) {
            throw new IOException("Failed to build URI for " + getDescription(), ex);
        }
    }

    @Override
    public String getDescription() {
        return "OpenDAL resource [" + getLocationString() + "]";
    }

    /**
     * Returns the location string for this resource (e.g. {@code opendal://dir/file.txt}
     * or {@code opendal+archive://dir/file.txt}).
     */
    public String getLocationString() {
        return getScheme() + "://" + path;
    }

    private String getScheme() {
        return operatorName != null ? DEFAULT_PROTOCOL + "+" + operatorName : DEFAULT_PROTOCOL;
    }

    private Metadata statMetadata() throws IOException {
        try {
            return operator.stat(path);
        } catch (OpenDALException ex) {
            throw translateException("Failed to stat " + getDescription(), ex);
        }
    }

    private IOException translateException(String message, OpenDALException ex) {
        if (ex.getCode() == OpenDALException.Code.NotFound) {
            FileNotFoundException fnfe = new FileNotFoundException(getDescription() + " does not exist");
            fnfe.initCause(ex);
            return fnfe;
        }
        return new IOException(message + ": " + ex.getMessage(), ex);
    }

    static String normalizePath(String rawPath) {
        String trimmed = rawPath.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        String unified = trimmed.replace('\\', '/');
        boolean trailingSlash = unified.endsWith("/");
        String[] parts = unified.split("/", -1);
        Deque<String> segments = new ArrayDeque<>();
        for (String part : parts) {
            if (part.isEmpty() || ".".equals(part)) {
                continue;
            }
            if ("..".equals(part)) {
                if (segments.isEmpty()) {
                    throw new IllegalArgumentException(
                            "OpenDAL resource path cannot traverse outside operator root: '" + rawPath + "'");
                }
                segments.removeLast();
            } else {
                segments.addLast(part);
            }
        }
        if (segments.isEmpty()) {
            return "";
        }
        String joined = String.join("/", segments);
        return trailingSlash ? joined + "/" : joined;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof OpenDALResource that)) {
            return false;
        }
        return this.operator == that.operator
                && this.path.equals(that.path)
                && Objects.equals(this.operatorName, that.operatorName);
    }

    @Override
    public int hashCode() {
        return Objects.hash(System.identityHashCode(operator), path, operatorName);
    }
}
