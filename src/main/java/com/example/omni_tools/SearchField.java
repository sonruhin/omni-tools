package com.example.omni_tools;

import net.minecraft.class_11908;
import net.minecraft.class_2561;
import net.minecraft.class_327;
import net.minecraft.class_342;

import java.util.function.Consumer;

/**
 * The search box of the Ender Chest screen (CLIENT ONLY). A normal text field with two differences:
 *  - Enter sends the text (the server answers with a request or a list of players),
 *  - while it has the focus it swallows every key, so typing an "e" does not close the chest and a digit does not swap a hotbar slot
 *    (the same trick the vanilla anvil name field uses). Escape still closes the screen: the screen handles it before the field.
 */
final class SearchField extends class_342 {
    private static final int ENTER = 257;
    private static final int KP_ENTER = 335;

    private final Consumer<String> onEnter;

    SearchField(class_327 font, int x, int y, int w, int h, Consumer<String> onEnter) {
        super(font, x, y, w, h, class_2561.method_43470("Search player"));
        this.onEnter = onEnter;
        method_1880(40);
        method_47404(class_2561.method_43470("Search player..."));
    }

    @Override
    public boolean method_25404(class_11908 in) {
        if (!method_25370()) return super.method_25404(in);
        int key = in.method_74228();
        if (key == ENTER || key == KP_ENTER) {
            onEnter.accept(method_1882());
            return true;
        }
        super.method_25404(in);
        return key != 256; // everything except Escape is "used" by the field while it has the focus
    }
}
