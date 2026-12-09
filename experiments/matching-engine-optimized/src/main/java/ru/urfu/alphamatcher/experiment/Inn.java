package ru.urfu.alphamatcher.experiment;

import java.util.List;

/** Syntax and checksum only; this is not verification against a tax authority. */
public final class Inn {
    private static final int[] LEGAL = {2, 4, 10, 3, 5, 9, 4, 6, 8};
    private static final int[] FIRST = {7, 2, 4, 10, 3, 5, 9, 4, 6, 8};
    private static final int[] SECOND = {3, 7, 2, 4, 10, 3, 5, 9, 4, 6, 8};

    private Inn() { }

    public record Validation(String value, int length, boolean digitsOnly, boolean supportedLength,
                             boolean nonZero, List<Integer> actualDigits, List<Integer> calculatedDigits) {
        public Validation {actualDigits=List.copyOf(actualDigits);calculatedDigits=List.copyOf(calculatedDigits);}
        public boolean formatValid() { return digitsOnly && supportedLength; }
        public boolean valid() {return formatValid() && nonZero && actualDigits.equals(calculatedDigits);}
    }
    /** Both checks of a 12-digit value are executed and recorded, even if the first fails. */
    public static Validation inspect(String value) {
        String v=value==null?"":value;
        boolean digits=v.matches("[0-9]+"), length=v.length()==10||v.length()==12;
        List<Integer> actual=List.of(),calculated=List.of();
        if(digits&&length) {
            actual=v.length()==10?List.of(v.charAt(9)-'0'):List.of(v.charAt(10)-'0',v.charAt(11)-'0');
            calculated=v.length()==10?List.of(digit(v,LEGAL)):List.of(digit(v,FIRST),digit(v,SECOND));
        }
        return new Validation(v,v.length(),digits,length,!v.isEmpty()&&v.chars().anyMatch(c->c!='0'),actual,calculated);
    }

    public static boolean valid(String value) {
        return inspect(value).valid();
    }

    private static int digit(String value, int[] weights) {
        int sum = 0;
        for (int i = 0; i < weights.length; i++) sum += (value.charAt(i) - '0') * weights[i];
        return sum % 11 % 10;
    }
}
