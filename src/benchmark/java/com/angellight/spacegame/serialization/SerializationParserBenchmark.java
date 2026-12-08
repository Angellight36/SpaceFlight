package com.angellight.spacegame.serialization;

import java.lang.management.ManagementFactory;
import java.util.Arrays;
import java.util.Locale;

/** Measures nested snapshot parser cost without involving networking, rendering, or packet construction. */
public final class SerializationParserBenchmark {
    private static volatile double checksum;

    private SerializationParserBenchmark() { }

    public static void main(String[] arguments) {
        int iterations = arguments.length == 0 ? 100 : Integer.parseInt(arguments[0]);
        String input = snapshotText(128);
        run(input, Math.max(10, iterations / 10));
        double[] wallSamples = new double[5];
        double[] cpuSamples = new double[5];
        double[] allocationSamples = new double[5];
        for (int trial = 0; trial < wallSamples.length; trial++) {
            long allocationStart = allocatedBytes();
            long cpuStart = cpuNanos();
            long wallStart = System.nanoTime();
            run(input, iterations);
            wallSamples[trial] = (System.nanoTime() - wallStart) / (double) iterations;
            cpuSamples[trial] = (cpuNanos() - cpuStart) / (double) iterations;
            long allocationEnd = allocatedBytes();
            allocationSamples[trial] = allocationStart < 0 || allocationEnd < 0 ? -1 : (allocationEnd - allocationStart) / (double) iterations;
        }
        Arrays.sort(wallSamples);
        Arrays.sort(cpuSamples);
        Arrays.sort(allocationSamples);
        System.out.println("entities input_bytes iterations median_ns_per_parse median_cpu_ns_per_parse median_allocated_bytes_per_parse checksum");
        System.out.printf(Locale.ROOT, "%d %d %d %.2f %.2f %.2f %.9g%n", 128, input.length(), iterations, wallSamples[2], cpuSamples[2], allocationSamples[2], checksum);
    }

    private static void run(String input, int iterations) {
        double total = checksum;
        for (int i = 0; i < iterations; i++) {
            DataNode parsed = SerializationParser.parse(input);
            total += parsed.get("World").get("Entities").get("Entity127").get("Physics").get("Speed").asDouble();
        }
        checksum = total;
    }

    private static String snapshotText(int entityCount) {
        StringBuilder text = new StringBuilder(entityCount * 160);
        text.append("World{\nUpdate:1200\nEntities{\n");
        for (int i = 0; i < entityCount; i++) {
            text.append("Entity").append(i).append("{\nID:").append(i + 1).append("\nName:\"Body ").append(i).append("\"\nPhysics{\nX:").append(i * 1.25).append("\nY:").append(-i * 0.75).append("\nSpeed:").append(i * 0.5).append("\nHeading:").append(i * 0.01).append("\n}\nVisible:true\n}\n");
        }
        text.append("Size:").append(entityCount).append("\n}\n}\n");
        return text.toString();
    }

    private static long cpuNanos() {
        var bean = ManagementFactory.getThreadMXBean();
        return bean.isCurrentThreadCpuTimeSupported() && bean.isThreadCpuTimeEnabled() ? bean.getCurrentThreadCpuTime() : 0;
    }

    private static long allocatedBytes() {
        var bean = ManagementFactory.getThreadMXBean();
        if (!(bean instanceof com.sun.management.ThreadMXBean allocationBean)) {
            return -1;
        }
        if (!allocationBean.isThreadAllocatedMemorySupported() || !allocationBean.isThreadAllocatedMemoryEnabled()) {
            return -1;
        }
        return allocationBean.getThreadAllocatedBytes(Thread.currentThread().getId());
    }
}
