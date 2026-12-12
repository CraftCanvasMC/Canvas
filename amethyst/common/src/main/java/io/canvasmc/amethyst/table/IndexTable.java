package io.canvasmc.amethyst.table;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntArrays;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import org.jetbrains.annotations.UnmodifiableView;

/**
 * Distinct values in insertion order, each with a stable index. Every table in the report should use this
 *
 * @param <T>
 *     the generic type
 *
 * @author dueris
 */
public final class IndexTable<T> {

    private final List<T> values = new ObjectArrayList<>();
    private final Object2IntOpenHashMap<T> index = new Object2IntOpenHashMap<>();
    private final IntArrayList positions = new IntArrayList();

    private int written;

    public IndexTable() {
        index.defaultReturnValue(-1);
    }

    public int add(final T value) {
        final int existing = index.getInt(value);
        if (existing != -1) {
            return existing;
        }

        values.add(value);
        index.put(value, values.size() - 1);
        return values.size() - 1;
    }

    // the values added since the last call
    @UnmodifiableView
    public List<T> unwritten() {
        final List<T> fresh = Collections.unmodifiableList(values.subList(written, values.size()));
        for (int i = written; i < values.size(); i++) {
            positions.add(i);
        }

        written = values.size();
        return fresh;
    }

    public List<T> unwrittenSorted(final Comparator<? super T> order) {
        final int size = values.size() - written;
        final int[] sorted = new int[size];
        for (int i = 0; i < size; i++) {
            sorted[i] = written + i;
        }

        IntArrays.quickSort(sorted, (a, b) -> order.compare(values.get(a), values.get(b)));

        positions.size(values.size());
        final List<T> fresh = new ObjectArrayList<>(size);
        for (int rank = 0; rank < size; rank++) {
            positions.set(sorted[rank], written + rank);
            fresh.add(values.get(sorted[rank]));
        }

        written = values.size();
        return fresh;
    }

    public int position(final int index) {
        return positions.getInt(index);
    }
}
