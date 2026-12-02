package com.whileytrue.hivecraft.client;

import java.util.function.IntConsumer;
import java.util.function.IntFunction;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/** A slider over whole numbers, lowest to highest, that words itself. */
class IntSlider extends AbstractSliderButton {
    private final int lowest;
    private final int highest;
    private final IntFunction<Component> words;
    private final IntConsumer changed;

    IntSlider(int width, int lowest, int highest, int start, IntFunction<Component> words, IntConsumer changed, Component tooltip) {
        super(0, 0, width, 20, CommonComponents.EMPTY, (Mth.clamp(start, lowest, highest) - lowest) / (double) (highest - lowest));
        this.lowest = lowest;
        this.highest = highest;
        this.words = words;
        this.changed = changed;
        this.setTooltip(Tooltip.create(tooltip));
        this.updateMessage();
    }

    private int number() {
        return Mth.clamp((int) Math.round(this.lowest + this.value * (this.highest - this.lowest)), this.lowest, this.highest);
    }

    /** Moves the slider to a number without telling anyone: for a slider another setting has pushed. */
    void set(int number) {
        this.value = (Mth.clamp(number, this.lowest, this.highest) - this.lowest) / (double) (this.highest - this.lowest);
        this.updateMessage();
    }

    @Override
    protected void updateMessage() {
        this.setMessage(this.words.apply(this.number()));
    }

    @Override
    protected void applyValue() {
        this.changed.accept(this.number());
    }
}
