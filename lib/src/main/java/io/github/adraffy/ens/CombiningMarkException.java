package io.github.adraffy.ens;

/**
 * A combining mark that cannot be used on its base.
 * <ul>
 * <li>{@link ENSIP15#CM_UNSUPPORTED}: the mark is not in the label's group</li>
 * <li>{@link ENSIP15#CM_INVALID_BASE}: the base is not primary in the label's group (a group without a combining mark whitelist)</li>
 * </ul>
 */
public class CombiningMarkException extends NormException {
    
    public final int cp;
    public final int base;
    public final Group group;
    
    CombiningMarkException(String kind, String reason, int cp, int base, Group group) {
        super(kind, reason);
        this.cp = cp;
        this.base = base;
        this.group = group;
    }
    
}
