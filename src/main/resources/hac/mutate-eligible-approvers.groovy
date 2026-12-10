def uid = '__UID__'
def action = '__ACTION__'
def team = '__TEAM__'

def rows = flexibleSearchService.search("SELECT {pk} FROM {PromotionApprovalConfig} WHERE {code}='" + team + "'").result
if (rows == null || rows.isEmpty()) {
    println "ERROR=No PromotionApprovalConfig " + team
    return
}
def cfg = rows[0]
def user = userService.getUserForUID(uid)
def set = new LinkedHashSet()
if (cfg.eligibleApprovers != null) {
    set.addAll(cfg.eligibleApprovers)
}
if ('REMOVE'.equalsIgnoreCase(action)) {
    set.remove(user)
} else {
    set.add(user)
}
cfg.eligibleApprovers = set
modelService.save(cfg)
println "OK=" + action + ";UID=" + uid + ";TEAM=" + team + ";SIZE=" + set.size()
