package cn.quicknotice.reader;

import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;

final class TextLookup {
    static String normalize(String text){
        return Normalizer.normalize(text,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)
                .replaceAll("[\\s\\p{Z}]+","");
    }

    static boolean matches(String original,String query){
        String term=normalize(query);
        if(term.isEmpty())return false;
        if(term.matches("[a-z0-9]+"))
            return Pattern.compile("(?<![a-z0-9])"+term+"(?![a-z0-9])")
                    .matcher(Normalizer.normalize(original,Normalizer.Form.NFKC).toLowerCase(Locale.ROOT)).find();
        return normalize(original).contains(term);
    }

    static List<String> quotes(String text,String query){
        List<String> matches=new ArrayList<>();
        // Keep clauses together, including qualifications separated by commas or semicolons.
        String paragraphs=text.replaceFirst("^([^。！？\\r\\n]{1,40}(?:通知|通告|公告|说明))\\R","$1\n\n");
        for(String sentence:paragraphs.split("(?<=[。！？!?])\\s*|\\R\\s*\\R")){
            String quote=sentence.trim();
            if(matches(quote,query))matches.add(quote);
        }
        return matches;
    }
}
