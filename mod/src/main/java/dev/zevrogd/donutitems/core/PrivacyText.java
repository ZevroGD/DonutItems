package dev.zevrogd.donutitems.core;

/** What the mod sends, in plain words. One source for the /donutitems privacy command and the menu. */
public final class PrivacyText {
    public static final String[] LINES = {
        "Sharing is ON by default. Turn it off in /donutitems > Settings and nothing is sent.",
        "While sharing is ON and you are on donutsmp.net, each Auction House page you open sends: the item, its name and enchantments, the count, the price, and the seller and time left if the screen shows them.",
        "It also sends a random per-install id (the server stores only a hash of it) and the mod and Minecraft versions.",
        "Your Minecraft name is sent, and shown on the public leaderboard, while 'Show my name on the leaderboard' is ON (the default). Turn it off and no name is sent.",
        "The chart only asks the DonutItems server for prices of the item you name. It sends nothing about you.",
        "The mod never clicks, pages or types anything. It only reads what the server already shows you."
    };

    private PrivacyText() {}
}
