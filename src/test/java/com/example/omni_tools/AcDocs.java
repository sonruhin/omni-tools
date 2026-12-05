package com.example.omni_tools;
public final class AcDocs {
    public static void main(String[] a) {
        StringBuilder b = new StringBuilder();
        for (AcCheck.Cat c : AcCheck.Cat.values()) {
            b.append("\n### ").append(c.label).append("\n\n| Id | Name | Status | Default | Threshold VL | Decay/min | Cooldown ms | Base confidence | Note |\n|---|---|---|---|---|---|---|---|---|\n");
            for (AcCheck k : AcCheck.of(c)) {
                b.append("| ").append(k.id).append(" | ").append(k.name).append(" | ").append(k.impl).append(" | ").append(k.runs() ? "on, monitor-only" : "off")
                 .append(" | ").append(k.runs() ? String.valueOf(k.threshold) : "-").append(" | ").append(k.runs() ? String.valueOf(k.decayPerMin) : "-")
                 .append(" | ").append(k.runs() ? String.valueOf(k.cooldownMs) : "-").append(" | ").append(k.runs() ? String.valueOf(k.confidence) : "-")
                 .append(" | ").append(k.note.isEmpty() ? k.desc : k.desc + " " + k.note).append(" |\n");
            }
        }
        System.out.print(b);
    }
}
