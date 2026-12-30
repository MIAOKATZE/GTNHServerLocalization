package ru.glitchless.serverlocalization.chat;

import net.minecraft.entity.Entity;
import net.minecraft.event.HoverEvent;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.ChatComponentTranslation;
import net.minecraft.util.ChatStyle;
import net.minecraft.util.IChatComponent;
import ru.glitchless.serverlocalization.lang.StringTranslateHelper;

import java.util.regex.Matcher;

/** Resolves translations before packet serialization, preserving component arguments and their styles. */
public final class ChatTranslationResolver {
    private ChatTranslationResolver() {}

    public static IChatComponent resolve(IChatComponent component) {
        return component == null ? null : resolveTree(component, false);
    }

    // appendSibling and the translation constructor both reparent their arguments.
    private static IChatComponent resolveTree(IChatComponent component, boolean detach) {
        IChatComponent result = null;
        ChatComponentTranslation translation = component instanceof ChatComponentTranslation
                ? (ChatComponentTranslation) component : null;
        if (translation != null) {
            String template = StringTranslateHelper.chatTemplate(translation.getKey());
            if (template != null) {
                try {
                    result = format(template, translation.getFormatArgs());
                } catch (IllegalArgumentException ignored) {
                    // Only this template falls back to the client. Other nodes can still be resolved.
                }
            }
        }
        if (result == null && !detach && !hasTranslatableChildren(component)) {
            return component;
        }
        if (result == null && translation != null) {
            Object[] original = translation.getFormatArgs();
            Object[] args = new Object[original.length];
            for (int i = 0; i < args.length; i++) {
                args[i] = original[i] instanceof IChatComponent
                        ? resolveTree((IChatComponent) original[i], true) : original[i];
            }
            result = new ChatComponentTranslation(translation.getKey(), args);
        } else if (result == null && component instanceof ChatComponentText) {
            result = new ChatComponentText(((ChatComponentText) component).getChatComponentText_TextValue());
        } else if (result == null) {
            result = component.createCopy();
            result.getSiblings().clear();
        }
        // Inspect only the locally declared event. Descendants inherit it when reattached.
        ChatStyle style = component.getChatStyle().createShallowCopy().setParentStyle(null);
        HoverEvent hover = style.getChatHoverEvent();
        if (hover != null && hover.getAction() == HoverEvent.Action.SHOW_TEXT) {
            style.setChatHoverEvent(new HoverEvent(hover.getAction(), resolve(hover.getValue())));
        }
        result.setChatStyle(style);
        for (Object sibling : component.getSiblings()) {
            result.appendSibling(resolveTree((IChatComponent) sibling, true));
        }
        return result;
    }

    // Match vanilla's %s / %N$s / %% grammar, retaining component objects instead of flattening their text.
    private static IChatComponent format(String template, Object[] args) {
        ChatComponentText result = new ChatComponentText("");
        Matcher matcher = ChatComponentTranslation.stringVariablePattern.matcher(template);
        int offset = 0;
        int nextArg = 0;
        while (matcher.find()) {
            appendLiteral(result, template.substring(offset, matcher.start()));
            String token = matcher.group();
            if ("%%".equals(token)) {
                result.appendText("%");
            } else if ("s".equals(matcher.group(2))) {
                int index = matcher.group(1) == null ? nextArg++ : Integer.parseInt(matcher.group(1)) - 1;
                if (index < 0 || index >= args.length) {
                    throw new IllegalArgumentException("Missing translation argument");
                }
                result.appendSibling(resolveArg(args[index]));
            } else {
                throw new IllegalArgumentException("Unsupported translation format: " + token);
            }
            offset = matcher.end();
        }
        appendLiteral(result, template.substring(offset));
        return result;
    }

    private static void appendLiteral(IChatComponent result, String literal) {
        if (!literal.isEmpty()) {
            // Vanilla validates text between placeholders with String.format as well.
            result.appendText(String.format(literal));
        }
    }

    private static IChatComponent resolveArg(Object arg) {
        if (arg instanceof IChatComponent) {
            return resolveTree((IChatComponent) arg, true);
        }
        if (arg instanceof Entity) {
            return resolveTree(((Entity) arg).func_145748_c_(), true);
        }
        if (arg instanceof ItemStack) {
            return new ChatComponentText(((ItemStack) arg).getDisplayName());
        }
        return new ChatComponentText(String.valueOf(arg));
    }

    private static boolean hasTranslatableChildren(IChatComponent component) {
        HoverEvent hover = component.getChatStyle().getChatHoverEvent();
        if (hover != null && hover.getAction() == HoverEvent.Action.SHOW_TEXT) {
            return true;
        }
        if (component instanceof ChatComponentTranslation) {
            for (Object arg : ((ChatComponentTranslation) component).getFormatArgs()) {
                if (arg instanceof IChatComponent) return true;
            }
        }
        for (Object sibling : component.getSiblings()) {
            if (sibling instanceof ChatComponentTranslation || hasTranslatableChildren((IChatComponent) sibling)) {
                return true;
            }
        }
        return false;
    }
}
