package io.canvasmc.amethyst.profile;

import com.google.protobuf.MessageLite;
import io.canvasmc.amethyst.proto.Metadata;
import io.canvasmc.amethyst.proto.PartInfo;
import io.canvasmc.amethyst.proto.Report;
import io.canvasmc.amethyst.proto.Section;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.UnsupportedOptionsException;
import org.tukaani.xz.XZOutputStream;

public final class ReportFiles {

    public static final int FORMAT_VERSION = 1;
    public static final String REPORT_SUFFIX = ".report";
    public static final String PARTS_SUFFIX = ".parts";
    public static final String PART_SUFFIX = ".part";

    // note: we need the format like this so that when we sort files by their name
    //       it will match numeric order properly so 10.part wont come before 2.part
    public static final String NUM_FORM = "%05d";

    public static final String METADATA = "metadata";
    public static final String TIMELINE = "timeline";
    public static final String SAMPLES = "samples";

    // internal sections start with _, they only live in the parts and are dropped when stitched
    public static final String PART_INFO = "_part";
    public static final String START_METADATA = "_metadata";

    private static final int BUFFER = 1 << 16;
    private static final int XZ_PRESET = 6;
    private static final int XZ_DICTIONARY = 4 << 20;
    private static final int XZ_DEPTH_LIMIT = 512;

    private ReportFiles() {
    }

    public static Section section(final String id, final MessageLite message) {
        return Section.newBuilder()
            .setId(id)
            .setData(message.toByteString())
            .build();
    }

    public static Path partFile(final Path parts, final int index, final String suffix) {
        return parts.resolve(String.format(NUM_FORM, index) + suffix);
    }

    public static void writePart(final Path parts, final int index, final Report part) throws IOException {
        final Path file = partFile(parts, index, PART_SUFFIX);
        final Path temporary = parts.resolve(file.getFileName() + ".tmp");
        try (final OutputStream out = Files.newOutputStream(temporary)) {
            part.writeTo(out);
        }

        Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public static void stitch(final Path parts, final List<Section> closing, final Path report) throws IOException {
        final List<Path> files = parts(parts);
        final Path temporary = report.resolveSibling(report.getFileName() + ".tmp");
        try (final OutputStream out = xz(Files.newOutputStream(temporary))) {
            write(files, closing, out);
        } catch (final IOException | RuntimeException thrown) {
            // failed, delete the temporary file
            Files.deleteIfExists(temporary);
            throw thrown;
        }

        Files.move(temporary, report, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    static List<Path> parts(final Path parts) throws IOException {
        final List<Path> out = new ObjectArrayList<>();
        try (final DirectoryStream<Path> files = Files.newDirectoryStream(parts, "*" + PART_SUFFIX)) {
            files.forEach(out::add);
        }

        out.sort(null);
        return out;
    }

    static boolean recover(final Path parts, final Path report) throws IOException {
        final List<Path> files = parts(parts);
        if (files.isEmpty()) {
            return false;
        }

        final Metadata.Builder metadata = Metadata.newBuilder();
        long endMicros = 0L;
        for (final Path file : List.of(files.getFirst(), files.getLast())) {
            try (final InputStream in = Files.newInputStream(file)) {
                for (final Section section : Report.parseFrom(in).getSectionsList()) {
                    switch (section.getId()) {
                        case START_METADATA -> metadata.mergeFrom(section.getData());
                        case PART_INFO -> {
                            final long toMicros = PartInfo.parseFrom(section.getData()).getToMicros();
                            endMicros = Math.max(endMicros, toMicros);
                        }
                        default -> {
                        }
                    }
                }
            }
        }

        metadata.setStopReason(Metadata.StopReason.STOP_REASON_RECOVERED)
            .setParts(files.size())
            .setDurationMicros(endMicros)
            .addWarnings(
                "Recovered after the server stopped without saving the profile, the time after the last part is missing"
            );

        if (metadata.getStartEpochMillis() != 0L) {
            metadata.setEndEpochMillis(metadata.getStartEpochMillis() + endMicros / 1000L);
        }

        stitch(parts, List.of(section(METADATA, metadata.build())), report);
        return true;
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

    private static void write(
        final List<Path> files,
        final List<Section> closing,
        final OutputStream out
    ) throws IOException {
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

    // stitching only happens once per profile, so its worth the extra cpu usage for a smaller file
    private static OutputStream xz(final OutputStream out) throws IOException {
        final LZMA2Options options;
        try {
            options = new LZMA2Options(XZ_PRESET);
        } catch (final UnsupportedOptionsException thrown) {
            throw new IOException(thrown);
        }

        // setup options
        options.setDictSize(XZ_DICTIONARY);
        options.setNiceLen(LZMA2Options.NICE_LEN_MAX);
        options.setDepthLimit(XZ_DEPTH_LIMIT);

        return new XZOutputStream(new BufferedOutputStream(out, BUFFER), options);
    }
}
