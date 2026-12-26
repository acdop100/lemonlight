package io.wispforest.limelight.impl.util;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public class Observable<T> {
    private volatile T value;
    private final List<Consumer<T>> observers = new CopyOnWriteArrayList<>();

    protected Observable(T initialValue) {
        this.value = initialValue;
    }

    public static <T> Observable<T> of(T initialValue) {
        return new Observable<>(initialValue);
    }

    public T get() {
        return value;
    }

    public void set(T newValue) {
        if (Objects.equals(this.value, newValue)) return;
        this.value = newValue;
        notifyObservers(newValue);
    }

    public void observe(Consumer<T> observer) {
        observers.add(observer);
    }

    protected void notifyObservers(T newValue) {
        for (var observer : observers) {
            observer.accept(newValue);
        }
    }
}
