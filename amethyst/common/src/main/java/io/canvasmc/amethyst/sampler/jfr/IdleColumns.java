package io.canvasmc.amethyst.sampler.jfr;

import io.canvasmc.amethyst.proto.IdleRuns;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

public final class IdleColumns {

    private final long intervalMicros;

    private final LongArrayList times = new LongArrayList();
    private final IntArrayList stacks = new IntArrayList();
    private final IntArrayList threads = new IntArrayList();
    private final LongArrayList samples = new LongArrayList();

    private long lastStartMicros;

    public IdleColumns(final long intervalNanos) {
        this.intervalMicros = intervalNanos / 1000L;
    }

    public void add(final long timeMicros, final int stack, final int thread, final long _samples) {
        times.add(timeMicros);
        stacks.add(stack);
        threads.add(thread);
        samples.add(_samples);
    }

    public IdleRuns write() {
        final IdleRuns.Builder out = IdleRuns.newBuilder();
        for (final Run run : runs()) {
            out
                .addStartMicrosDelta(run.start - lastStartMicros)
                .addLengthMicros(run.end - run.start)
                .addStack(run.stack)
                .addThread(run.thread)
                .addSamples(run.samples);
            lastStartMicros = run.start;
        }

        times.clear();
        stacks.clear();
        threads.clear();
        samples.clear();
        return out.build();
    }

    private List<Run> runs() {
        final int[] order = IntStream.range(0, times.size()).toArray();
        IntArrays.quickSort(order, (a, b) -> {
            final int byThread = Integer.compare(threads.getInt(a), threads.getInt(b));
            return byThread != 0 ? byThread : Long.compare(times.getLong(a), times.getLong(b));
        });

        final List<Run> runs = new ObjectArrayList<>();
        for (final int i : order) {
            final long time = times.getLong(i);
            final int stack = stacks.getInt(i);
            final int thread = threads.getInt(i);
            final long end = time + samples.getLong(i) * intervalMicros;

            if (!runs.isEmpty() && runs.getLast().continues(time, stack, thread, intervalMicros / 2L)) {
                runs.getLast().extend(end, samples.getLong(i));
                continue;
            }

            runs.add(new Run(time, stack, thread, end, samples.getLong(i)));
        }

        runs.sort(Comparator.comparingLong((run) -> run.start));
        return runs;
    }

    private static final class Run {

        private final long start;
        private final int stack;
        private final int thread;

        private long end;
        private long samples;

        private Run(final long start, final int stack, final int thread, final long end, final long samples) {
            this.start = start;
            this.stack = stack;
            this.thread = thread;
            this.end = end;
            this.samples = samples;
        }

        private boolean continues(final long time, final int stack, final int thread, final long jitter) {
            return this.thread == thread && this.stack == stack && Math.abs(time - end) <= jitter;
        }

        private void extend(final long end, final long samples) {
            this.end = end;
            this.samples += samples;
        }
    }
}
