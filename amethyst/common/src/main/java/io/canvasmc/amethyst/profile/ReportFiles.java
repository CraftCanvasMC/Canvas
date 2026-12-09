package io.canvasmc.amethyst.profile;

import com.google.protobuf.MessageLite;
import io.canvasmc.amethyst.proto.Report;
import io.canvasmc.amethyst.proto.Section;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;

public final class ReportFiles {

    public static final int FORMAT_VERSION = 1;
    public static final String PART_SUFFIX = ".part";

    // note: we need the format like this so that when we sort files by their name
    //       it will match numeric order properly so 10.part wont come before 2.part
    public static final String NUM_FORM = "%05d";

    private ReportFiles() {
    }

    public static Section section(final String id, final MessageLite message) {
        return Section.newBuilder()
            .setId(id)
            .setData(message.toByteString())
            .build();
    }

    public static void writePart(final Path parts, final int index, final Report part) throws IOException {
        final Path file = parts.resolve(String.format(NUM_FORM, index) + PART_SUFFIX);
        final Path temporary = parts.resolve(file.getFileName() + ".tmp");
        try (final OutputStream out = Files.newOutputStream(temporary)) {
            part.writeTo(out);
        }

        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static List<Path> parts(final Path parts) throws IOException {
        final List<Path> out = new ArrayList<>();
        try (final DirectoryStream<Path> files = Files.newDirectoryStream(parts, "*" + PART_SUFFIX)) {
            files.forEach(out::add);
        }

        out.sort(null);
        return out;
    }

    public static void stitch(final Path parts, final List<Section> closing, final Path report) throws IOException {
        final List<Path> files = parts(parts);
        final Path temporary = report.resolveSibling(report.getFileName() + ".tmp");
        try (final OutputStream out = new GZIPOutputStream(Files.newOutputStream(temporary))) {
            for (final Path file : files) {
                final Report part;
                try (final InputStream in = Files.newInputStream(file)) {
                    part = Report.parseFrom(in);
                }

                final Report.Builder kept = Report.newBuilder().setFormatVersion(FORMAT_VERSION);
                for (final Section section : part.getSectionsList()) {
                    if (!section.getId().startsWith("_")) {
                        kept.addSections(section);
                    }
                }

                kept.build().writeTo(out);
            }

            Report.newBuilder().setFormatVersion(FORMAT_VERSION).addAllSections(closing).build().writeTo(out);
        }

        Files.move(temporary, report, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static void delete(final Path parts) throws IOException {
        if (!Files.isDirectory(parts)) {
            return;
        }

        try (final DirectoryStream<Path> files = Files.newDirectoryStream(parts)) {
            for (final Path file : files) {
                Files.delete(file);
            }
        }

        Files.delete(parts);
    }
}
