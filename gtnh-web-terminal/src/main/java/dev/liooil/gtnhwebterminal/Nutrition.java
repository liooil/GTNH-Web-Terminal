package dev.liooil.gtnhwebterminal;

/** GTNH 2.9.3 SpiceOfLife.cfg. Used only when the native evaluator would dereference a null player. */
final class Nutrition {
    static boolean supports(String formula) {
        return formula!=null && formula.replaceAll("\\s","").equals(
            "MAX(IF(count>=4&&distinct_food_groups_eaten<=5,(1-(count-4)/8),1),IF((count-8)<food_hunger_value,1/MAX(food_hunger_value,2),0))");
    }

    static float factor(int count,int groups,int hunger) {
        return Math.max(count>=4 && groups<=5?1-(count-4)/8f:1f,count-8<hunger?1f/Math.max(hunger,2):0);
    }
}