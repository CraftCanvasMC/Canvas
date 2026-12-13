package io.canvasmc.amethyst.sampler.jfr;

import io.canvasmc.amethyst.proto.SampleSet;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;

// one kind of sample, one column per field, until the part is written
final class SampleColumns {

    private final LongArrayList times = new LongArrayList();
    private final IntArrayList stacks = new IntArrayList();
    private final IntArrayList threads = new IntArrayList();
    private final LongArrayList handles = new LongArrayList();
    private final IntArrayList phases = new IntArrayList();
    private final LongArrayList values = new LongArrayList();
    private final IntArrayList classNames = new IntArrayList();

    private long lastTimeMicros;

    void add(
        final long timeMicros,
        final int stack,
        final int thread,
        final long handle,
        final int phase,
        final long value,
        final int className
    ) {
        times.add(timeMicros);
        stacks.add(stack);
        threads.add(thread);
        handles.add(handle);
        phases.add(phase);
        values.add(value);
        classNames.add(className);
    }

    // by thread then time, back to back samples of one thread compress a lot better
    SampleSet write(final boolean enabled, final IntUnaryOperator stringPosition) {
        final SampleSet.Builder out = SampleSet.newBuilder().setEnabled(enabled);
        final int[] order = IntStream.range(0, times.size()).toArray();
        IntArrays.mergeSort(order, (a, b) -> {
            final int byThread = Integer.compare(threads.getInt(a), threads.getInt(b));
            return byThread != 0 ? byThread : Long.compare(times.getLong(a), times.getLong(b));
        });

        for (final int i : order) {
            final long timeMicros = times.getLong(i);
            out
                .addTimeMicrosDelta(timeMicros - lastTimeMicros)
                .addStack(stacks.getInt(i))
                .addThread(threads.getInt(i))
                .addHandle(handles.getLong(i))
                .addPhaseValue(phases.getInt(i))
                .addValue(values.getLong(i))
                .addClassName(stringPosition.applyAsInt(classNames.getInt(i)));
            lastTimeMicros = timeMicros;
        }

        times.clear();
        stacks.clear();
        threads.clear();
        handles.clear();
        phases.clear();
        values.clear();
        classNames.clear();

        return out.build();
    }
}
