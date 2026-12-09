package com.simplemotionblur;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.util.ChatComponentText;

/** Client command: /motionblur <0-9>  (0 turns it off). */
public class MotionBlurCommand extends CommandBase {

    @Override
    public String getCommandName() {
        return "motionblur";
    }

    @Override
    public String getCommandUsage(ICommandSender sender) {
        return "/motionblur <0-9>  (0 = off, currently " + MotionBlurMod.strength + ")";
    }

    @Override
    public void processCommand(ICommandSender sender, String[] args) throws CommandException {
        if (args.length != 1) {
            throw new WrongUsageException(getCommandUsage(sender));
        }
        int value = parseInt(args[0], 0, 9);
        MotionBlurMod.setStrength(value);
        sender.addChatMessage(new ChatComponentText(
                value == 0 ? "Motion blur off" : "Motion blur strength set to " + value));
    }

    @Override
    public boolean canCommandSenderUseCommand(ICommandSender sender) {
        return true;
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 0;
    }
}
