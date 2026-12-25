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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import org.apache.opendal.Operator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.Resource;

class OpenDALResourceTest {

    @Test
    void readWriteAndMetadataOnMemoryBackend() throws IOException {
        try (Operator operator = Operator.of("memory", Map.of())) {
            verifyResourceLifecycle(operator, false);
        }
    }

    @Test
    void readWriteAndMetadataOnFsBackend(@TempDir Path tempDir) throws IOException {
        try (Operator operator =
                Operator.of("fs", Map.of("root", tempDir.toAbsolutePath().toString()))) {
            verifyResourceLifecycle(operator, true);

            // Verify directory semantics on fs backend.
            operator.createDir("subdir/");
            OpenDALResource dirResource = new OpenDALResource(operator, "subdir/");
            assertThat(dirResource.exists()).isTrue();
            assertThat(dirResource.isReadable()).isFalse();
            assertThat(dirResource.isWritable()).isFalse();
            assertThat(dirResource.getFilename()).isNull();
            assertThatThrownBy(dirResource::getInputStream).isInstanceOf(FileNotFoundException.class);
            assertThatThrownBy(dirResource::getOutputStream).isInstanceOf(IOException.class);
        }
    }

    @Test
    void handlesRootAndNormalizedRelativePaths() throws IOException {
        try (Operator operator = Operator.of("memory", Map.of())) {
            OpenDALResource root = new OpenDALResource(operator, "");
            assertThat(root.getPath()).isEmpty();
            assertThat(root.getFilename()).isNull();
            assertThat(root.isWritable()).isFalse();
            assertThat(root.getURI()).isEqualTo(URI.create("opendal:///"));
            assertThatThrownBy(root::getOutputStream).isInstanceOf(IOException.class);

            OpenDALResource namedRoot = new OpenDALResource(operator, "/", "archive");
            assertThat(namedRoot.getPath()).isEmpty();
            assertThat(namedRoot.getURI()).isEqualTo(URI.create("opendal+archive:///"));

            assertThat(new OpenDALResource(operator, "./").getPath()).isEmpty();
            assertThat(new OpenDALResource(operator, "dir/../").getPath()).isEmpty();
            assertThat(new OpenDALResource(operator, "a//b/./c.txt").getPath()).isEqualTo("a/b/c.txt");

            Resource fromRoot = root.createRelative("child/file.txt");
            assertThat(((OpenDALResource) fromRoot).getPath()).isEqualTo("child/file.txt");
        }
    }

    @Test
    void createsRelativeResourcesAndRejectsRootEscape() throws IOException {
        try (Operator operator = Operator.of("memory", Map.of())) {
            OpenDALResource base = new OpenDALResource(operator, "/a/b/file.txt", "archive");
            assertThat(base.getPath()).isEqualTo("a/b/file.txt");
            assertThat(base.getOperatorName()).isEqualTo("archive");
            assertThat(base.getURI()).isEqualTo(URI.create("opendal+archive://a/b/file.txt"));
            assertThat(base.getDescription()).isEqualTo("OpenDAL resource [opendal+archive://a/b/file.txt]");

            Resource sibling = base.createRelative("sibling.txt");
            assertThat(sibling).isInstanceOf(OpenDALResource.class);
            OpenDALResource siblingOpenDal = (OpenDALResource) sibling;
            assertThat(siblingOpenDal.getPath()).isEqualTo("a/b/sibling.txt");
            assertThat(siblingOpenDal.getOperatorName()).isEqualTo("archive");

            Resource parentRelative = base.createRelative("../c/other.txt");
            assertThat(((OpenDALResource) parentRelative).getPath()).isEqualTo("a/c/other.txt");

            assertThatThrownBy(() -> base.createRelative("../../../escape.txt"))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new OpenDALResource(operator, "a:/../../escape.txt"))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> new OpenDALResource(operator, "file.txt", "bad_name"))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void encodesSpacesAndNonAsciiCharactersInUri() throws IOException {
        try (Operator operator = Operator.of("memory", Map.of())) {
            OpenDALResource spaced = new OpenDALResource(operator, "my folder/hello world.txt");
            try (OutputStream out = spaced.getOutputStream()) {
                out.write("spaced".getBytes(StandardCharsets.UTF_8));
            }
            assertThat(spaced.exists()).isTrue();
            assertThat(spaced.getURI().toASCIIString()).isEqualTo("opendal://my%20folder/hello%20world.txt");
            assertThat(spaced.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("spaced");

            OpenDALResource unicode = new OpenDALResource(operator, "docs/测试.txt");
            try (OutputStream out = unicode.getOutputStream()) {
                out.write("utf8".getBytes(StandardCharsets.UTF_8));
            }
            assertThat(unicode.getURI().toASCIIString()).startsWith("opendal://docs/%");
            assertThat(unicode.getContentAsString(StandardCharsets.UTF_8)).isEqualTo("utf8");
        }
    }

    @Test
    void equalsAndHashCodeReflectOperatorAndNormalizedPath() {
        try (Operator op1 = Operator.of("memory", Map.of());
                Operator op2 = Operator.of("memory", Map.of())) {
            OpenDALResource r1 = new OpenDALResource(op1, "/dir/file.txt");
            OpenDALResource r2 = new OpenDALResource(op1, "dir/./file.txt");
            OpenDALResource r3 = new OpenDALResource(op2, "dir/file.txt");
            OpenDALResource r4 = new OpenDALResource(op1, "dir/file.txt", "named");

            assertThat(r1).isEqualTo(r2).hasSameHashCodeAs(r2);
            assertThat(r1).isNotEqualTo(r3);
            assertThat(r1).isNotEqualTo(r4);
        }
    }

    private static void verifyResourceLifecycle(Operator operator, boolean expectLastModified) throws IOException {
        OpenDALResource resource = new OpenDALResource(operator, "docs/data.bin");
        assertThat(resource.exists()).isFalse();
        assertThat(resource.isReadable()).isFalse();
        assertThat(resource.isWritable()).isTrue();
        assertThat(resource.getFilename()).isEqualTo("data.bin");
        assertThat(resource.getURI()).isEqualTo(URI.create("opendal://docs/data.bin"));

        assertThatThrownBy(resource::getInputStream).isInstanceOf(FileNotFoundException.class);
        assertThatThrownBy(resource::contentLength).isInstanceOf(FileNotFoundException.class);

        // Write > 16KB to exercise streaming buffer flushes.
        byte[] payload = new byte[40_000];
        Arrays.fill(payload, (byte) 'x');
        payload[0] = 'A';
        payload[payload.length - 1] = 'Z';

        try (OutputStream out = resource.getOutputStream()) {
            out.write(payload);
        }

        assertThat(resource.exists()).isTrue();
        assertThat(resource.isReadable()).isTrue();
        assertThat(resource.contentLength()).isEqualTo(payload.length);
        assertThat(resource.getMetadata().isFile()).isTrue();
        if (expectLastModified) {
            assertThat(resource.lastModified()).isGreaterThan(0L);
        } else {
            assertThat(resource.lastModified()).isGreaterThanOrEqualTo(0L);
        }

        try (InputStream in = resource.getInputStream()) {
            assertThat(in.readAllBytes()).isEqualTo(payload);
        }
    }
}
