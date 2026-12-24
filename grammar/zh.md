Format: 1

Chinese constructions by HSK level.
How to add or correct an entry: [README.md](README.md).

From [Chinese Zero to Hero's grammar list](https://github.com/openlanguageprofiles/olp-zh-zerotohero) (CC0), with what finds each in a sentence, in simplified and traditional characters, by Yomitori.

# HSK 1

## 没 在 V (呢)
not V-ing

- Example: 他们没在看电视 (呢)。 = They’re not watching TV.
- Find: `[没沒]在[^，,、。！？!?；;：:\n]{1,8}?(?:呢)?`
- Id: `zh_048`

# HSK 2

## ……的时候
the time when …

- Example: 我18岁的时候来过北京。 = I’ve come to Beijing when I was 18.
- Find: `的[时時]候`
- Id: `zh_075`

## 已经 V/A 了
already V/A

- Example: 我已经工作两年多了。 = I already worked for over two years.
- Find: `已[经經][^，,、。！？!?；;：:\n]{1,8}?[了瞭]`
- Id: `zh_076`

## 因为……所以……
because… so…

- Example: 因为不好吃，所以我不吃。 = Because it’s not tasty, so I won’t eat it.
- Find: `因[为為爲][^。！？!?；;\n]{1,14}?所以`
- Id: `zh_082`

## 从 N1 到 N2
from N1 to N2

- Example: 从老人到孩子都喜欢吃苹果。 = From old to young, all like to eat apples.
- Find: `[从從][^，,、。！？!?；;：:\n]{1,8}?到`
- Id: `zh_097`

## 不要/别 V 了
stop doing V

- Example: 不要/别玩儿手机了！ = Stop playing with your phone!
- Find: `(?:不要|[别別彆])(?!人|的|[处處])[^，,、。！？!?；;：:\n]{1,8}?[了瞭]`
- Id: `zh_100`

## 比 N V (O V) 得 A
V (O) more A than N

- Example: 他比我学(汉语学)得快。 = He learns (Chinese) more quickly than I do.
- Find: `比(?![赛賽]|[较較]|如|方|例)[^，,、。！？!?；;：:\n]{1,8}?得`
- Id: `zh_109`

## N 不是……吗？
is N not…

- Example: 你不是北京人吗？ = Aren’t you a Beijinger?
- Find: `不[是昰][^。！？!?；;\n]{1,14}?[吗嗎]`
- Id: `zh_112`

## 没有 V 过
haven’t V’ed

- Example: 他们没有来过我家。 = They have never been to my place.
- Find: `[没沒]有?[^，,、。！？!?；;：:\n]{1,8}?[过過]`
- Id: `zh_115`

## 虽然……但是
although…

- Example: 虽然是晴天，但是还是很冷。 = Even though it's sunny, it's still cold.
- Find: `[虽雖]然[^。！？!?；;\n]{1,14}?但[是昰]`
- Id: `zh_116`

## V 过 # 次 O
V’ed O # times

- Example: 他们坐过三次飞机。 = They have taken a plane three times.
- Find: `[过過][一二两兩三四五六七八九十几幾好多\d]+次`
- Id: `zh_117`

## V 过 PLACE # 次
V’ed to PLACE # times

- Example: 我们来过三次中国。 = We have been to China three times.
- Find: `[过過][^，,、。！？!?；;：:\n]{1,8}?次`
- Id: `zh_118`

## TIME (就) 要 V 了
about to V in TIME

- Example: 下个星期我们(就)要考试了。 = We are about to have an exam in just a week.
- Find: `(?:就|快)要[^，,、。！？!?；;：:\n]{1,8}?[了瞭]`
- Id: `zh_119`

# HSK 3

## V1了就 V2
V2 as soon as V1

- Example: 爸爸回来了我们就吃饭。 = We’ll eat when dad comes back.
- Find: `[了瞭]就`
- Id: `zh_125`

## 又……又……
not only… but also…

- Example: 这个西瓜又大又甜。 = This watermelon is big and sweet.
- Find: `又[^。！？!?；;\n]{1,14}?又`
- Id: `zh_137`

## 越来越 A (了)
more and more A

- Example: 你最近越来越帅了。 = You’re more and more handsome these days.
- Find: `越[来來]越[^，,、。！？!?；;：:\n]{1,8}?(?:[了瞭])?`
- Id: `zh_141`

## 对 N 感兴趣/有兴趣
interested in N

- Example: 他们对中国电影感兴趣。 = They are interested in Chinese movies.
- Find: `[对對][^，,、。！？!?；;：:\n]{1,8}?(?:感[兴興]趣|有[兴興]趣)`
- Id: `zh_151`

## 对 N 没兴趣
not interested in N

- Example: 他们对中国电影没兴趣。 = They are not interested in Chinese movies.
- Find: `[对對][^，,、。！？!?；;：:\n]{1,8}?[没沒]有?[兴興]趣`
- Id: `zh_152`

## 越 V1/A1 越 V2/A2
the more V1/A1 the more V2/A2

- Example: 我们越聊越开心。 = The more we chat, the more joyous we are.
- Find: `越(?![来來])[^，,、。！？!?；;：:\n]{1,8}?越(?![来來])`
- Id: `zh_161`

## N1 跟 N2 一样
N1 is like N2

- Example: 你的眼睛跟大熊猫一样。 = Your eyes are like pandas’ [eyes].
- Find: `跟[^，,、。！？!?；;：:\n]{1,8}?(?<!不)一[样樣]`
- Id: `zh_162`

## 没有 N (这么/那么) A
not as A as N

- Example: 我的汉语没有他那么好。 = My Chinese is not as good as his.
- Find: `[没沒]有[^，,、。！？!?；;：:\n]{1,8}?(?:[这這][么麼麽]|那[么麼麽])`
- Id: `zh_164`

## A 得多/多了
much more A

- Example: 今天的作业比昨天多得多。 = Today's homework is much more than yesterday’s.
- Find: `得多`
- Id: `zh_166`

## 把 Ｏ Ｖ 了
V’ed the O

- Example: 我把钱包忘了。 = I forgot my/the wallet.
- Find: `把[^，,、。！？!?；;：:\n]{1,8}?[了瞭]`
- Id: `zh_168`

## # 左右
approximately #

- Example: 周末我一般十点左右起床。 = I usually get up at around 10 o'clock on weekends.
- Find: `左右`
- Id: `zh_170`

## 把 O V 在/到 PLACE
V’d the O to PLACE

- Example: 我把照片放在你包里了。 = I put the photo in your bag.
- Find: `把[^，,、。！？!?；;：:\n]{1,8}?(?:在|到)`
- Id: `zh_173`

## 一边 V1 一边 V2
V1 while V2

- Example: 他一边唱歌一边跳舞。 = He sang while he danced.
- Find: `一[边邊][^，,、。！？!?；;：:\n]{1,8}?一[边邊]`
- Id: `zh_175`

## 先……再/又……然后……
First, then, then, …

- Example: 我先坐了公共汽车，又坐了地铁，然后才到小刚家。 = I first took the bus, then took the subway, and then went to Xiaogang's house.
- Find: `先[^。！？!?；;\n]{1,14}?(?:再|又)[^。！？!?；;\n]{1,14}?然[后後]`
- Id: `zh_178`

## 除了 N 以外
except N

- Example: 除了这个汉字以外，别的我都认识。 = Except for this Chinese character, I know everything else.
- Find: `除[了瞭][^，,、。！？!?；;：:\n]{1,8}?以外`
- Id: `zh_179`

## 除了……(以外)，还……
not only…, but also…

- Example: 上网除了看新闻(以外)，还可以听音乐。 = In addition to watching the news, you can listen to music too.
- Find: `除[了瞭][^。！？!?；;\n]{1,14}?(?:以外)?[还還]`
- Id: `zh_180`

## A 极了
extremely A

- Example: 今天天气冷极了。 = The weather is extremely cold today.
- Find: `[极極][了瞭]`
- Id: `zh_182`

## 如果……(的话), 就……
if …, then…

- Example: 如果你太累的话，就休息一会儿。 = If you are too tired, take a break.
- Find: `如果[^。！？!?；;\n]{1,14}?(?:的[话話])?就`
- Id: `zh_183`

## 只要……就……
as long as

- Example: 只要我有时间，就一定跟你去旅游。 = As long as I have time, I will definitely travel with you.
- Find: `[只祇秖衹隻]要[^。！？!?；;\n]{1,14}?就`
- Id: `zh_188`

## V 出来
V and produce an outcome

- Example: 这个字你能写出来吗? = Can you write (out) this word?
- Find: `[出齣][来來]`
- Id: `zh_190`

## V 下来
V down

- Example: 我真希望时间能慢下来。 = I really hope that time can slow down.
- Find: `下[来來]`
- Id: `zh_192`

## O 不/没 被/叫/让 S V
O is not V’ed by S

- Example: 问题还没有被解决呢。 = The problem has not been solved yet.
- Find: `[不没沒]被`
- Id: `zh_197`

## 只有……才……
only if

- Example: 只有写完作业，才能看电视。 = You can watch TV only if you finish your homework.
- Find: `[只祇秖衹隻]有[^。！？!?；;\n]{1,14}?[才纔]`
- Id: `zh_198`

# HSK 4

## 不仅……也/还/而且……
Not only… but also…

- Example: 我不仅看过《泰坦尼克号》，也看过《诺丁山》。 = I have not only seen Titanic, but also Notting Hill.
- Find: `不[仅僅][^。！？!?；;\n]{1,14}?(?:而且|也|[还還])`
- Id: `zh_199`

## 从来没 V/A 过
never have V’ed, never have been A

- Example: 他爸爸妈妈从来没这么高兴过。 = His father and mother have never been so happy.
- Find: `[从從][来來][没沒][^，,、。！？!?；;：:\n]{1,8}?[过過]`
- Id: `zh_202`

## 即使……也……
even if…, still…

- Example: 即使冬天很冷，他也每天去操场跑步。 = Even if it’s very cold in winter, he still goes to the playground to job every day.
- Find: `即使[^。！？!?；;\n]{1,14}?也`
- Id: `zh_206`

## V 得正好
V’ed at just the right time

- Example: 你来得正好。 = You came at just the right time.
- Find: `得正好`
- Id: `zh_209`

## 挺 A 的
quite A

- Example: 我挺喜欢这个地方的。 = I quite like this place.
- Find: `挺[^，,、。！？!?；;：:\n]{1,8}?的`
- Id: `zh_220`

## 首先……其次……
First… second…

- Example: 应聘时，首先要穿正式的衣服，其次不要紧张。 = At the job interview, first [you] should wear formal clothing, and second don't be nervous.
- Find: `首先[^。！？!?；;\n]{1,14}?其次`
- Id: `zh_227`

## 对……来说
for, as for

- Example: 对我来说，学习机会更重要。 = For me, learning opportunities are more important.
- Find: `[对對][^。！？!?；;\n]{1,14}?[来來][说說説]`
- Id: `zh_244`

## 既..... 又/也/还……
not only… but also…

- Example: 散步既可以活动身体，又可以减肥。 = Walking can [allow you to] both move the body and lose weight.
- Find: `既[^。！？!?；;\n]{1,14}?(?:又|也|[还還])`
- Id: `zh_262`

## 连 O 也/都 V
even V O

- Example: 你太厉害了，连中文报纸都看得懂。 = You are so awesome/skilled you can even understand Chinese newspapers.
- Find: `[连連][^，,、。！？!?；;：:\n]{1,8}?(?:也|都)`
- Id: `zh_287`

## 无论/不管 Q 都
regardless of Q

- Example: 无论/不管做什么事都要注意方法，正确的方法可以让我们做得更好。 = Regardless of what you do, choose the right [lit. pay attention to] your methods. The right way can make us do better.
- Find: `(?:[无無][论論]|不管)[^，,、。！？!?；;：:\n]{1,8}?都`
- Id: `zh_290`

## ……的同时
at the same time when…

- Example: 在学习汉语的同时，我还了解了中国的文化。 = While learning Chinese (at the same time), I also learned about Chinese culture.
- Find: `的[同衕][时時]`
- Id: `zh_293`

## 再……也......
no matter how… still…

- Example: 事情已经发生了，你再后悔也无法改变，别伤心了。 = Things have already happened, no matter how you regret it you (still) won’t be able to change it, don't be sad.
- Find: `再(?![见見]|[说說説]|[来來])[^，,、。！？!?；;：:\n]{1,8}?也`
- Id: `zh_295`

## 和/跟 N 相反
to be the opposite of N

- Example: 调查结果和他们想的几乎完全相反。 = The results of the survey are almost completely the opposite of what they thought.
- Find: `(?:[和咊龢]|跟)[^，,、。！？!?；;：:\n]{1,8}?相反`
- Id: `zh_300`

## V 起来
V up

- Example: 你这样躺着看书对眼晴不好，快坐起来！ = If you lie down and read a book, it is not good for your eyes. Sit up quick!
- Find: `起[来來]`
- Id: `zh_319`

## 可 V/A 了
really A/V

- Example: 今天天气可热了。 = The weather is really hot today.
- Find: `可(?![能以是昰做爱愛怕惜靠见見乐樂])[^，。、？]{1,4}[了瞭]`
- Id: `zh_331`

## 拿……来说
take… for example

- Example: 拿我来说，我已经学了十年汉语了。 = Take me, for example, I’ve been learning Chinese for 10 years.
- Find: `[拿拏][^。！？!?；;\n]{1,14}?[来來][说說説]`
- Id: `zh_339`

## 为了 V1 而 V2
V2 in order to V1

- Example: 不少动物为了保护自己而改变身体的颜色。 = Many animals change the color of their body in order to protect themselves.
- Find: `[为為爲][了瞭][^，,、。！？!?；;：:\n]{1,8}?而`
- Id: `zh_348`

## 把 N1 叫作 N2
call N1 N2

- Example: 中国人把黄河叫作“母亲河” 。 = The Chinese call the Yellow River "Mother River."
- Find: `把[^，,、。！？!?；;：:\n]{1,8}?[叫呌]作`
- Id: `zh_356`

## V1 着 V1 着 V2了
V2’ed while V1-ing

- Example: 她讲着讲着就笑了。 = As she was speaking, she started to laugh.
- Find: `(.)[着著]\1[着著]`
- Id: `zh_362`

## 一……就……
as soon as … then …

- Example: 她一回家就看电视。 = As soon as she gets home, (then) she watches TV.
- Find: `一(?![分样樣个個箇起些点點])[^，,、。！？!?；;：:\n]{1,8}?就`
- Id: `zh_363`

# HSK 5

## ……得很/得不行/得不得了
very/so/extremely

- Example: 这个地方这么热闹，孩子们高兴得很/得不行/得不得了。 = The place is so lively, the children are very/so/extremely happy.
- Find: `(?:得不得[了瞭]|得不行|得很)`
- Id: `zh_391`

## N 似的
like N

- Example: 我不敢相信这是真的，好像做梦似的。 = I can't believe this is true, it seems like a dream.
- Find: `似的`
- Id: `zh_407`

## A 得什么似的
so A (to an extreme)

- Example: 他背着重重的电脑包挤地铁，下班回到家累得什么似的。 = He squeezed into the [crowded] subway with [his] heavy computer bag, and he was so tired when he got home from work.
- Find: `得什[么麼麽]似的`
- Id: `zh_408`

## V 来 V 去
V around

- Example: 小狗追着自己的尾巴， 在草地上跑来跑去。 = The dog chased his tail and ran around on the grass.
- Find: `(.)[来來]\1去`
- Id: `zh_422`

## V 了/掉 算了
might as well V

- Example: 不就是一个空瓶子吗？扔掉算了。 = Isn't it just an empty bottle? Might as well throw it away.
- Find: `(?:[了瞭]|掉)算[了瞭]`
- Id: `zh_429`

## V 得过来 / V 不过来
can finish V / cannot finish V

- Example: 天上的星星那么多，谁数得过来呀？ = There are so many stars in the sky, who can count them (out)?
- Find: `[得不][过過][来來]`
- Id: `zh_436`

## 与 N 相当
equivalent to N

- Example: 开车打电话的人的反应速度与醉酒者相当。 = The reaction speed of the person who calls while driving is equivalent to a drunk.
- Find: `[与與][^，,、。！？!?；;：:\n]{1,8}?相[当噹當]`
- Id: `zh_441`

## 为 S 所 V
is V’ed by S

- Example: 有了科学，大自然就可以更好地为人所用。 = With science, nature can be better used by mankind.
- Find: `[为為爲][^，,、。！？!?；;：:\n]{1,8}?所(?!以|有)`
- Id: `zh_457`

## V 得过
can V and overcome

- Example: 跟别人谈论起军事来，没有人说得过他。 = Talking to others about military affairs, no one can win arguments (lit. talk) over him.
- Find: `得[过過]`
- Id: `zh_459`

## V 不起
cannot

- Example: 他家里很穷，买不起灯，一到晚上就不能读书。 = His family is very poor and can't afford a lamp, [so he] can’t read at night.
- Find: `不起`
- Id: `zh_480`

## V 得起
can stand/tolerate

- Example: 经得起时间考验的朋友才算是真正的朋友。 = A friend who can stand the test of time is a true friend.
- Find: `得起`
- Id: `zh_481`

## 一来(是)……二来(是)……
First… secondly…

- Example: 我到这里看看大家，一(来)是给大家送水果，二(来)是看看大家过节还有什么难处。 = I am here to see everyone, one [reason] is to bring fruit to everyone, another [reason] is to see if anyone has any difficulties over the holidays.
- Find: `一[来來][^。！？!?；;\n]{1,14}?二[来來]`
- Id: `zh_508`

## 与其……(倒)不如……
Instead of… it’s better to…

- Example: 与其堵在路上，倒不如改乘公交出行。 = Instead of being stuck on the road, it would be better to use public transit instead.
- Find: `[与與]其[^。！？!?；;\n]{1,14}?(?:倒)?不如`
- Id: `zh_544`

## 除非……否则……
unless

- Example: 除非再给我一个星期，否则我们无法完成任务。 = Unless you give me another week, (otherwise) we can't complete the task.
- Find: `除非[^。！？!?；;\n]{1,14}?否[则則]`
- Id: `zh_556`

## 把……V 着
(imperative)

- Example: 你把书带着。 = Bring your book.
- Find: `把[^。！？!?；;\n]{1,14}?[着著]`
- Id: `zh_568`

## 把 O (给) V 了
have V’ed the O

- Example: 我把这事(给)忘了。 = I forgot about this matter.
- Find: `把[^，,、。！？!?；;：:\n]{1,8}?[给給][^，,、。！？!?；;：:\n]{1,8}?[了瞭]`
- Id: `zh_569`

# HSK 6

## 别提多……了
indescribably

- Example: 这个人办事，别提多负责了。 = This person does things, don't mention more responsibility.
- Find: `[别別彆]提多[^。！？!?；;\n]{1,14}?[了瞭]`
- Id: `zh_580`

## 未免 太 A 了
can’t say it’s not too A

- Example: 警察赶到时未免太迟了。 = The police arrived rather too late. (Lit. you can’t say they didn’t arrive too late.)
- Find: `未免太[^，,、。！？!?；;：:\n]{1,8}?[了瞭]`
- Id: `zh_592`

## 未免 有些/有点 A
can’t say it’s not a bit A

- Example: 拒绝他的建议未免有些/有点失礼。 = It’s rather a bit rude to reject his suggestions. (Lit. you can’t say it’s not rude.)
- Find: `未免有[些点點]`
- Id: `zh_593`

## 仅仅/只不过……而已
only

- Example: 他的工作是警察， 写小说仅仅是他的业余爱好而已。 = His works as a policeman, and writing novels is just his hobby (that’s all).
- Find: `(?:[仅僅][仅僅]|[只祇秖衹隻]不[过過])[^。！？!?；;\n]{1,14}?而已`
- Id: `zh_594`

## 说 V/A 就 V/A
V without thinking, be A without thinking

- Example: 挺好的工作，怎么说不干就不干了？ = Very good job, how come you quit just like that (without thinking)?
- Find: `[说說説](.{1,2})就\1`
- Id: `zh_611`

## V/A 得要命
V so much one could die, so A one could die

- Example: 五个小时没碰手机，我空虚得要命。 = I didn't touch my cell phone for five hours, and I feel so empty [from not having anythnig to do] I could die.
- Find: `得要命`
- Id: `zh_612`

## 犹如 N (一般/般) A
as A as N (metaphorically)

- Example: 公司的劣质产品气坏了消费者，顾客的愤怒情绪犹如火山爆发(一般/般)难以控制。 = The company's inferior products have angered consumers, and their anger is as difficult to control as a volcanic eruption.
- Find: `[犹猶]如[^，,、。！？!?；;：:\n]{1,8}?(?:(?:一般|般))?`
- Id: `zh_624`

## 和……相比
compared to…

- Example: 和10年前相比，人们要经历更多次的职业选择。 = People have to go through more career choices compared to 10 years ago.
- Find: `[和咊龢][^。！？!?；;\n]{1,14}?相比`
- Id: `zh_625`

## 时而……时而……
sometimes… sometimes…

- Example: 阳光下，蝴蝶的颜色鲜艳极了，时而金黄，时而翠绿，时而由紫变蓝。 = In the sun, the color of the butterfly is very bright, sometimes golden, sometimes green, sometimes from purple to blue.
- Find: `[时時]而[^。！？!?；;\n]{1,14}?[时時]而`
- Id: `zh_629`

## 东 # M 西 # M
one here and one there, willy nilly

- Example: 客人还不走，我只好跟他东一句西一句地没话找话说。 = The guest is not leaving yet, so I have to talk aimlessly to him.
- Find: `[东東][一\d][^，,、。！？!?；;：:\n]{1,8}?西[一\d]`
- Id: `zh_636`

## (与其) V 倒不如 V
rather than V, it’s better to V

- Example: (与其)说这是一本像册，倒不如说这是他大半生的历史。 = This is not so much a photo album as the history of most of his life. (Lit. Rather than saying it’s a photo album, it’s better to say it’s the history of most of his life.)
- Find: `[与與]其[^。！？!?；;\n]{1,14}?倒不如`
- Id: `zh_649`

## 能 V 就 V
V if possible

- Example: 这个手机没用多久，能修就修，尽量别换新的。 = This mobile phone hasn’t been used for long. If it can be repaired, (then) repair it. Try not to replace it.
- Find: `能(.{1,2})就\1`
- Id: `zh_660`

## 左 # M N 右 # M N
one N after another

- Example: 妈妈左一个电话右一个电话地催他回家。 = Mother called him left and right (lit. with one call after another), trying to hurry him to come home.
- Find: `左[一\d][^，,、。！？!?；;：:\n]{1,8}?右[一\d]`
- Id: `zh_663`

## 莫非/难道 …… 不成
could it be that

- Example: 他大吃一惊，头脑中一片空白——莫非受了骗不成? = He was shocked and his mind was blank - could he possibly be deceived?
- Find: `(?:莫非|[难難]道)[^。！？!?；;\n]{1,14}?不成`
- Id: `zh_664`

## CLAUSE1 也好 CLAUSE2 也罢
it doesn’t matter whether CLAUSE1 or CLAUSE2

- Example: 开汽车也好，骑自行车也罢，行进中打电话都会影响注意力与反应能力。 = It doesn’t matter whether [you are] driving a car or riding a bicycle, making phone calls during the journey can affect attention and reaction ability.
- Find: `也好[^。！？!?；;\n]{1,14}?也[罢罷]`
- Id: `zh_669`

## (CLAUSE) S 尚且 V
even (CLAUSE) S V

- Example: 经济增长时，这个企业尚且如此，经济衰退时，企业肯定会出现生存问题。 = Even during economic growth, the company is (yet) like this. It will certainly face survival problems in economic recession.
- Find: `尚且`
- Id: `zh_678`

## 愈……愈……
the more… the more…

- Example: 愈是经营年画久了，他对年画就愈是热爱。 = The longer he has been selling New Year's paintings, the more he loves them.
- Find: `[愈癒][^。！？!?；;\n]{1,14}?[愈癒]`
- Id: `zh_681`

## 为……起见
for the sake of

- Example: 购买餐具后，为安全起见可先将餐具进行消毒处理。 = After you purchasing tableware, they can be disinfected in view of safety.
- Find: `[为為爲][^。！？!?；;\n]{1,14}?起[见見]`
- Id: `zh_684`

## (把)……放在眼里
take … seriously

- Example: 这点困难她根本不放在眼里。 = [As for] this (little bit of) difficulty, she didn't take it seriously at all.
- Find: `放在眼[里裏裡]`
- Id: `zh_691`
