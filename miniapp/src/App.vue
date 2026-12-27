<script lang='ts'>export default {}</script><style>
page{height:100%;background:#f2f0e8;color:#293127;font-family:-apple-system,BlinkMacSystemFont,"PingFang SC","Microsoft YaHei",sans-serif}
view,text,button,input,textarea,scroll-view,image{box-sizing:border-box}
/* #ifdef H5 */
uni-button{font-family:inherit;margin:0;line-height:1.45;font-size:14px;background:transparent;padding:0}
uni-button:after{display:none}
/* #endif */
button{margin:0;padding:0;border:0;background:transparent;line-height:1.45;font-size:inherit;color:inherit;border-radius:0}
button:after{border:none}
button[disabled]{color:#938f81!important;background:#ecebe4!important}

.phone{position:relative;display:flex;flex-direction:column;height:100vh;background:#f2f0e8;font-size:14px;color:#292e24;line-height:1.5}
.top{position:relative;flex:none;height:46px;line-height:46px;text-align:center;background:white;font-size:16px;font-weight:600}
.back{position:absolute;left:0;top:0;width:48px;height:46px;display:flex;align-items:center;justify-content:center}
.back image{width:21px;height:21px;filter:brightness(.4)}
.capsule{width:78px;height:29px;position:absolute;right:10px;top:8px;border:1px solid #e2e2e2;border-radius:20px;display:flex;align-items:center;justify-content:space-evenly;color:#111;font-size:15px}
.capsule text{font-weight:bold;letter-spacing:1px;border-right:1px solid #e6e6e6;line-height:16px;padding-right:8px}
.lens{width:15px;height:15px;border-radius:50%;border:2px solid #111;background:#111;box-shadow:inset 0 0 0 3px white}
.stage{position:relative;flex:1;min-height:0}
.body{position:absolute;left:0;top:0;width:100%;height:100%}
.body{z-index:1}
.pad{padding:17px 16px 34px}

.row{display:flex;align-items:center;gap:11px}
.between{justify-content:space-between}
.grow{min-width:0;flex:1}
.ellipsis{white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
.ic{width:18px;height:18px;flex-shrink:0}
.search{height:42px;padding:0 13px;border-radius:24px;gap:9px;background:#fff;border:1px solid #e7e5dc;box-shadow:0 2px 6px #54401a06}
.search input{font-size:14px}
.clear{font-size:20px;color:#888;padding:0 4px}
.setting{display:flex;align-items:center;gap:6px;font-weight:600;color:#545943;height:39px}
.chev{font-size:17px;line-height:18px;margin-top:-5px}
.filters{margin:13px 0 15px;gap:2px;justify-content:space-between}
.filter{font-size:13px;padding:6px 7px;border-radius:17px;color:#63634f}
.selected,.primary,.mini,.fab{background:#70784a;color:white}
.selected{padding:6px 14px;font-weight:600}
.card{padding:15px;background:#fff;box-shadow:0 2px 8px rgba(69,57,30,.055);border:1px solid #5651330b;border-radius:12px;margin-bottom:13px;overflow:hidden;overflow-wrap:anywhere}
.listing{padding:11px;gap:14px}
.listing:active,.mini:active,.primary:active,.fab:active,.secondary:active{opacity:.82}
.thumb,.small{width:88px;height:86px;border-radius:9px;flex:none}
.small{width:62px;height:62px}
.name{font-size:16px;font-weight:600;line-height:1.5;letter-spacing:.15px}
.sub,.by,.hint,.counter{font-size:13px;color:#77796e}
.sub{margin:5px 0 7px}
.dot{margin:0 7px}
.by,.hint,.counter{font-size:12px}
.open,.status{color:#5d6c39;font-size:12px}
.open{font-weight:500}
.status{background:#edf1df;padding:4px 9px;border-radius:7px;flex:none;font-weight:500}
.tab{display:flex;flex:1;flex-direction:column;align-items:center;justify-content:center;font-size:11px;gap:3px;color:#76766f;min-height:54px}
.tab image{width:24px;height:24px}
.active{color:#616e34;font-weight:600}
.tabs{border-top:1px solid #c6c39f;background:#f6f4ee;z-index:3;gap:0;flex:none;padding:3px 0 calc(3px + env(safe-area-inset-bottom))}
.fab{position:absolute;z-index:2;left:50%;bottom:19px;transform:translateX(-50%);padding:0 21px;height:44px;border-radius:25px;box-shadow:0 4px 12px #40472445;gap:7px;font-weight:600;font-size:15px;white-space:nowrap}
.fab image{width:17px;height:17px;border-radius:50%;background:#889258}
.empty{text-align:center;margin:110px auto 10px;color:#6a6a58;font-size:15px}
.empty image{width:40px;height:40px;margin-bottom:12px;opacity:.67}
.link{color:#596634;text-align:center;font-size:14px;font-weight:500;margin:10px auto 0;padding:7px 0}
.account{margin:0 2px 14px}
.avatar{display:inline-flex;justify-content:center;align-items:center;width:34px;height:34px;font-size:15px;color:#55603c;background:#e3e8d2;border-radius:50%;font-weight:600;flex:none}
.account .avatar{background:#798357;color:white}
.inbox{font-size:13px;gap:6px;color:#5e683d}
.panel{padding:19px 17px}
.desc,.rule,.note,.meetingline,.hint,.line,.message{line-height:1.8;white-space:pre-wrap;word-break:break-all}
.desc{margin-top:12px;color:#51564d}
.warn,.danger{color:#a14f3c}
.controls{margin-top:14px;justify-content:flex-end;flex-wrap:wrap}
.primary,.mini,.secondary{font-size:14px;font-weight:500;border-radius:32px;padding:7px 16px}
.primary{width:58%;min-width:160px;font-size:16px;font-weight:600;margin:21px auto 2px;padding:11px 12px}
.secondary{border:1px solid #bbc1a3;color:#626c40;padding:6px 15px;background:#fcfcf9}
.mini,.secondary{font-size:13px}
.meetingline,.person,.applicant,.review,.compose{margin-top:13px;padding-top:13px;border-top:1px solid #ecece5}
.meetingline,.line{color:#535d3b;font-size:14px}
.line{margin-top:14px}
.label{margin:16px 0 8px;font-weight:500}
.first{margin-top:0}
.upload{flex:none;height:84px;width:88px;border-radius:7px;border:1px dashed #b4b99a;display:flex;justify-content:center;align-items:center;flex-direction:column;color:#697246;font-size:12px;background:#f7f8f2;gap:5px;overflow:hidden}
.camera{width:26px;height:26px}
.fit{width:100%;height:100%}
.input{height:43px;border:1px solid #dfdfd6;background:#fff;padding:0 11px;border-radius:6px;font-size:14px}
.area{width:100%;height:87px;padding:10px;line-height:1.6}
.tall{height:140px}
.counter{text-align:right;margin-top:5px}
.options{gap:5px}
.option{border-radius:5px;border:1px solid #e5e5dd;padding:8px 3px;flex:auto;font-size:13px;color:#55594e}
.on{color:#586539;background:#eef1e3;border-color:#879165}
.hint{margin-top:10px}
.person{width:100%;padding:12px 0 6px}
.detail{padding:0}
.hero{width:100%;display:block;height:247px}
.info{padding:18px 17px 23px}
.large{font-size:18px}
.rule{margin-top:15px;padding:10px 12px;background:#f6f6f0;border-radius:6px;font-size:13px;color:#69705b}
.note{margin:6px 0 0 45px;font-size:13px;color:#51564d}
.bold{font-weight:600}
.actions{margin:16px 0 0}
.actions .link{margin:10px auto 0}
.message{margin-top:12px}
.self{text-align:right}
.bubble{display:inline-block;text-align:left;padding:7px 11px;border-radius:8px;background:#f3f3ef;max-width:86%}
.self .bubble{background:#e6edcf}
.shade{position:absolute;inset:0;top:0;left:0;right:0;bottom:0;z-index:10;display:flex;justify-content:center;align-items:center;background:#0008}
.dialog{width:79%;background:white;border-radius:12px;text-align:center;padding-top:25px;overflow:hidden;font-size:17px}
.dialog .desc{padding:0 21px 20px;font-size:14px;color:#707070;line-height:1.65}
.dialogbar{gap:0;border-top:1px solid #eee}
.dialogbar button{flex:1;line-height:49px;font-size:16px;font-weight:600}
.ok{border-left:1px solid #eee;color:#52668a}
@media(max-width:360px){.pad{padding:13px 10px 30px}.filter{font-size:12px;padding:6px}.selected{padding:6px 11px}.thumb{width:73px;height:78px}.name{font-size:15px}.option{font-size:12px}.panel{padding:15px 12px}.small{width:50px;height:50px}.row{gap:7px}}
/* #ifdef H5 */
@media(min-width:520px){.phone{max-width:406px;height:min(94vh,862px);margin:3vh auto;box-shadow:0 15px 65px #242b2329;border-radius:23px;overflow:hidden}.stage{overflow:hidden}uni-page-body{height:100vh;overflow:hidden;background:#e2e4dc}button,.listing,.capsule,.back,.upload,.account,.meetingline{cursor:pointer}}
/* #endif */

/* #ifdef H5 */
.phone uni-button{line-height:1.45;box-sizing:border-box}
.phone uni-button.setting{font-size:14px}
.phone uni-button.filter{line-height:19px}
.phone .dialogbar uni-button{line-height:49px}
.phone uni-button.option:not(.on){background:white}
/* #endif */

.stage{background:#efede5}
.field{position:absolute;left:0;top:27%;height:73%;width:100%;opacity:.72}
.mist{position:absolute;left:0;top:0;width:100%;height:100%;background:linear-gradient(180deg,#f4f3ec 0%,#f1eee6 30%,rgba(241,238,230,.96) 48%,rgba(241,238,230,.84) 60%,rgba(241,238,230,.38) 84%,rgba(241,238,230,.18) 100%)}
.market .body{height:calc(100% - 78px)}
.market .pad{padding-bottom:1px}
.fab{bottom:17px;background:#656e40}
.tabs{background:#faf9f4}
.controls button{margin:0}
.dialogbar button{margin:0;width:50%;font-size:16px}
.phone .tab{height:55px;font-size:11px}
.phone .setting{font-size:14px}
.phone .filter{line-height:19px}
.phone .primary{display:block}
.phone .filter:not(.selected){background:transparent}
.phone .secondary{color:#596336}
.setting,.inbox{margin:0}
.phone .link.danger{color:#984334}
.phone .link{width:fit-content;padding:8px 16px;border-radius:24px;background:rgba(255,255,255,.91)}
.phone .actions .link{background:#fff}

@media(max-height:730px){.market .body{height:calc(100% - 61px)}.fab{height:40px;bottom:11px}}

.phone .listing{min-height:110px}
.phone .setting,.phone .inbox,.phone .tab,.phone .person,.phone .dialogbar button{background:transparent;padding:0}
.phone .person{padding:12px 0 6px}
.phone .dialogbar button{line-height:49px}
.phone .tab{line-height:1.45}
.phone .link{background:#fff}
.phone .panel .link{padding:4px 3px}
.phone .account .avatar{color:#fff}
.phone .stage .review button{font-size:13px}
.phone .link.danger{background:#fff}
@media(min-height:780px){.listing{height:calc(25vh - 87px);max-height:148px}.listing .thumb{width:94px;height:94px}}
@media(min-width:520px) and (min-height:820px){.listing{height:calc(23.5vh - 87px);max-height:129px}}
@media(max-width:360px){.listing{min-height:103px}}
/* #ifdef MP-WEIXIN */
.phone{height:100vh}
.market .body{height:calc(100% - 75px)}
/* #endif */
.pad{min-height:100vh;padding-bottom:90px;background:linear-gradient(#f5f4ef,#eeeee2)}
.end{padding:16px;text-align:center;font-size:13px;color:#696e5c}
.account{margin-bottom:14px}
.account .hint{margin:0}
.primary,.secondary,.mini{display:block;text-align:center}
.area{box-sizing:border-box}
.wrap{flex-wrap:wrap}
.market .fab{position:fixed;bottom:calc(22px + env(safe-area-inset-bottom) + var(--window-bottom,0px))}
@media(min-width:520px){uni-page-body{height:auto;overflow:visible}.pad{max-width:460px;margin:auto}}
</style>
