package android.graphics; public class Color { public static int parseColor(String s){return 0xFF000000|Integer.parseInt(s.substring(1),16);} }
