package mp.kenimon;

public class SlotValidator {

    public static boolean isDepositSlot(int slot) {
        return isDepositSlotPlayer1(slot) || isDepositSlotPlayer2(slot);
    }

    public static boolean isDepositSlotPlayer1(int slot) {
        int[] depositBlue = {18, 19, 20, 21, 27, 28, 29, 30};
        for (int s : depositBlue) {
            if (s == slot)
                return true;
        }
        return false;
    }

    public static boolean isDepositSlotPlayer2(int slot) {
        int[] depositRed = {23, 24, 25, 26, 32, 33, 34, 35};
        for (int s : depositRed) {
            if (s == slot)
                return true;
        }
        return false;
    }

    public static int getDepositTeam(int slot) {
        if (isDepositSlotPlayer1(slot))
            return 1;
        if (isDepositSlotPlayer2(slot))
            return 2;
        return 0;
    }
}
