package com.cncamera.shell;

import com.cncamera.shell.CnHubCompat;
import net.minecraft.class_1268;
import net.minecraft.class_1269;
import net.minecraft.class_1271;
import net.minecraft.class_1657;
import net.minecraft.class_1792;
import net.minecraft.class_1799;
import net.minecraft.class_1836;
import net.minecraft.class_1838;
import net.minecraft.class_1937;
import net.minecraft.class_2561;

import java.util.List;

/**
 * Thin Shell Item delegating all right-click, block placement, and tooltip logic to Hot Engine.
 */
public class CamItem extends class_1792 {
    private final String kind;

    public CamItem(String kind, class_1793 settings) {
        super(settings);
        this.kind = kind;
    }

    public String getKind() {
        return kind;
    }

    @Override
    public class_1271<class_1799> method_7836(class_1937 world, class_1657 user, class_1268 hand) {
        class_1799 stack = user.method_5998(hand);
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) {
            return class_1271.method_22430(stack);
        }
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            return e.onItemUse(kind, world, user, hand);
        }
        return class_1271.method_22430(stack);
    }

    @Override
    public class_1269 method_7884(class_1838 context) {
        if (!CnHubCompat.isEnabled(CamBridge.MOD_ID)) {
            return class_1269.field_5811;
        }
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            return e.onItemUseOnBlock(kind, context);
        }
        return class_1269.field_5811;
    }

    @Override
    public void method_7851(class_1799 stack, class_1937 world, List<class_2561> tooltip, class_1836 context) {
        super.method_7851(stack, world, tooltip, context);
        CamHotEngine e = CamBridge.getEngine();
        if (e != null) {
            e.appendItemTooltip(kind, stack, world, tooltip, context);
        }
    }
}
