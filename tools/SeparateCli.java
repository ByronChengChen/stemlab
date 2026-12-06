package com.byron.stemlab;

import java.io.File;

/** JVM harness: runs the exact Android separation path on a desktop ONNX Runtime. */
public final class SeparateCli {
    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: SeparateCli <model.onnx> <mix.wav 44.1k stereo> <outDir> [threads]");
            System.exit(2);
        }
        int threads = args.length > 3 ? Integer.parseInt(args[3]) : 2;
        File out = new File(args[2]);
        long t0 = System.currentTimeMillis();
        try (OnnxSeparator sep = new OnnxSeparator(new File(args[0]), threads)) {
            System.out.println("session ready in " + (System.currentTimeMillis() - t0) + " ms");
            sep.separate(new File(args[1]), out, new OnnxSeparator.Listener() {
                @Override
                public void onChunk(int index, int total, long elapsedMs) {
                    System.out.println("chunk " + index + "/" + total + " elapsed " + elapsedMs + " ms");
                }

                @Override
                public boolean isCancelled() {
                    return false;
                }
            });
        }
        System.out.println("done in " + (System.currentTimeMillis() - t0) + " ms");
    }
}