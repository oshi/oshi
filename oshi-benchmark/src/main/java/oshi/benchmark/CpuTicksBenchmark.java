/*
 * Copyright 2026 The OSHI Project Contributors
 * SPDX-License-Identifier: MIT
 */
package oshi.benchmark;

import java.util.concurrent.TimeUnit;

import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.runner.Runner;
import org.openjdk.jmh.runner.RunnerException;
import org.openjdk.jmh.runner.options.Options;
import org.openjdk.jmh.runner.options.OptionsBuilder;

import oshi.hardware.CentralProcessor;
import oshi.hardware.CpuStats;
import oshi.util.GlobalConfig;

/**
 * Side-by-side benchmarks of JNA vs FFM implementations of {@link CentralProcessor#getProcessorCpuLoadTicks()}.
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@State(Scope.Benchmark)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(value = 1, jvmArgsPrepend = "--enable-native-access=ALL-UNNAMED")
public class CpuTicksBenchmark {

    private CentralProcessor jnaCpu;
    private CentralProcessor ffmCpu;
    private CpuStats jnaStats;
    private CpuStats ffmStats;

    /** Creates a new benchmark instance. Required by JMH for {@code @State} classes. */
    public CpuTicksBenchmark() {
    }

    /**
     * Initializes JNA and FFM {@link CentralProcessor} instances with memoization disabled.
     */
    @Setup
    public void setup() {
        GlobalConfig.set(GlobalConfig.OSHI_UTIL_MEMOIZER_EXPIRATION, 0);
        jnaCpu = new oshi.SystemInfo().getHardware().getProcessor();
        ffmCpu = new oshi.ffm.SystemInfo().getHardware().getProcessor();
        jnaStats = jnaCpu.createStatsSession();
        ffmStats = ffmCpu.createStatsSession();
    }

    /**
     * Closes the {@link CpuStats} sessions.
     */
    @TearDown
    public void tearDown() {
        jnaStats.close();
        ffmStats.close();
    }

    /**
     * Benchmarks the JNA implementation of {@link CentralProcessor#getProcessorCpuLoadTicks()}.
     *
     * @return per-processor tick counts
     */
    @Benchmark
    public long[][] jna() {
        return jnaCpu.getProcessorCpuLoadTicks();
    }

    /**
     * Benchmarks the FFM implementation of {@link CentralProcessor#getProcessorCpuLoadTicks()}.
     *
     * @return per-processor tick counts
     */
    @Benchmark
    public long[][] ffm() {
        return ffmCpu.getProcessorCpuLoadTicks();
    }

    /**
     * Benchmarks {@link CpuStats#getProcessorCpuLoadTicks()} on a JNA session.
     *
     * @return per-processor tick counts
     */
    @Benchmark
    public long[][] jnaSession() {
        return jnaStats.getProcessorCpuLoadTicks();
    }

    /**
     * Benchmarks {@link CpuStats#getProcessorCpuLoadTicks()} on an FFM session.
     *
     * @return per-processor tick counts
     */
    @Benchmark
    public long[][] ffmSession() {
        return ffmStats.getProcessorCpuLoadTicks();
    }

    /**
     * Standalone entry point for running this benchmark outside the fat jar.
     *
     * @param args command-line arguments (unused)
     * @throws RunnerException if the benchmark fails
     */
    public static void main(String[] args) throws RunnerException {
        Options opt = new OptionsBuilder().include(CpuTicksBenchmark.class.getSimpleName()).build();
        new Runner(opt).run();
    }
}
