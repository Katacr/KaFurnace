package org.katacr.kafurnace.render;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import org.bukkit.inventory.InventoryView;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.i18n.MessageService;

/** 使用 1.16 已公开的 InventoryView.Property 渲染熔炉进度。 */
public final class PropertyFurnaceRenderer implements FurnaceRenderer {
    private static final int DISPLAY_TOTAL = 200;
    private final Logger logger;
    private final MessageService messages;
    private final AtomicBoolean warningLogged = new AtomicBoolean();

    /** 创建带兼容失败限次日志的旧版公开 API 渲染器。 */
    public PropertyFurnaceRenderer(Logger logger, MessageService messages) {
        this.logger = logger;
        this.messages = messages;
    }

    /** 按总值优先、当前值随后写入火焰和箭头属性。 */
    @Override
    public void render(InventoryView view, FurnaceSnapshot snapshot) {
        boolean supported = true;
        supported &= view.setProperty(InventoryView.Property.TICKS_FOR_CURRENT_FUEL, DISPLAY_TOTAL);
        supported &= view.setProperty(InventoryView.Property.BURN_TIME, scaled(snapshot.burnProgress()));
        supported &= view.setProperty(InventoryView.Property.TICKS_FOR_CURRENT_SMELTING, DISPLAY_TOTAL);
        supported &= view.setProperty(InventoryView.Property.COOK_TIME, scaled(snapshot.cookProgress()));
        if (!supported && warningLogged.compareAndSet(false, true)) {
            logger.warning(messages.get("renderer.unsupported"));
        }
    }

    /** 把零到一的领域进度换算为旧版视图属性整数。 */
    private int scaled(double progress) {
        return (int) Math.round(Math.max(0.0D, Math.min(1.0D, progress)) * DISPLAY_TOTAL);
    }
}
