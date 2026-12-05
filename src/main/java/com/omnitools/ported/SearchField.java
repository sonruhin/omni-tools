package com.omnitools.ported;

import net.minecraft.client.input.KeyInput;
import net.minecraft.network.chat.Component;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.components.EditBox;

import java.util.function.Consumer;

/**
 * The search box nullToEmpty the Ender Chest screen (CLIENT ONLY). A normal text field with two differences:
 *  - Enter sends the text (the server answers with a request or a list nullToEmpty players),
 *  - while it has the focus it swallows every key, so typing an "e" does not close the chest and a digit does not swap a hotbar slot
 *    (the same trick the vanilla anvil name field uses). Escape still closes the screen: the screen handles it before the field.
 */
final class SearchField extends EditBox {
    private static final int ENTER = 257;
    private static final int KP_ENTER = 335;

    private final Consumer<String> onEnter;

    SearchField(TextRenderer font, int x, int y, int w, int h, Consumer<String> onEnter) {
        super(font, x, y, w, h, Component.literal("Search player"));
        this.onEnter = onEnter;
        setMaxLength(40);
        setPlaceholder(Component.literal("Search player..."));
    }

    @Override
    public boolean keyPressed(KeyInput in) {
        if (!isFocused()) return super.keyPressed(in);
        int key = in.getKeycode();
        if (key == ENTER || key == KP_ENTER) {
            onEnter.accept(getText());
            return true;
        }
        super.keyPressed(in);
        return key != 256; // everything except Escape is "used" by the field while it has the focus
    }
}
