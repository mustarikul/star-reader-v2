export interface Section {
  label: string;
  path: string;
  source: string;
}

export interface Category {
  label: string;
  root: Section;
  children: Section[];
  rootLabel?: string;
}

export interface NewsSourceMeta {
  id: 'ds' | 'tbs' | 'na';
  name: string;
  shortName: string;
  baseUrl: string;
  latest: Section;
  home: Section;
  categories: Category[];
}

export interface Article {
  url: string;
  title: string;
  imageUrl: string | null;
  category: string;
  source: 'ds' | 'tbs' | 'na';
  publishedAt: number;
}

export interface ArticleBlock {
  text: string;
  heading?: boolean;
  bullet?: boolean;
}

export interface ArticleDetail {
  url: string;
  title: string;
  imageUrl: string | null;
  category: string;
  source: 'ds' | 'tbs' | 'na';
  standfirst: string | null;
  published: string | null;
  author: string | null;
  blocks: ArticleBlock[];
}

export function sectionKey(section: Section): string {
  const clean = section.path === '/' ? 'top' : section.path.replace(/^\/+|\/+$/g, '').replace(/\//g, '_');
  return `${section.source}_${clean}`;
}

function cat(
  src: string,
  label: string,
  path: string,
  kids: Array<[string, string]> = [],
  rootLabel = 'All',
): Category {
  return {
    label,
    root: { label, path, source: src },
    children: kids.map(([kidLabel, kidPath]) => ({ label: kidLabel, path: kidPath, source: src })),
    rootLabel,
  };
}

export const ALL_SECTION: Section = { label: 'All', path: '/', source: 'all' };

export const DAILY_STAR_SOURCE: NewsSourceMeta = {
  id: 'ds',
  name: 'The Daily Star',
  shortName: 'Daily Star',
  baseUrl: 'https://www.thedailystar.net',
  latest: { label: 'Latest', path: '/todays-news', source: 'ds' },
  home: { label: 'Top News', path: '/top-news', source: 'ds' },
  categories: [
    cat('ds', 'Top News', '/top-news'),
    cat('ds', 'Latest', '/todays-news'),
    cat('ds', 'Front Page', '/'),
    cat('ds', 'News', '/news', [
      ['Politics', '/news/politics'],
      ['Governance', '/news/governance'],
      ['Crime and Justice', '/news/crime-justice'],
      ['Accidents and Fires', '/news/accidents-and-fires'],
      ['Technology', '/news/technology'],
      ['Education', '/news/education'],
      ['Healthcare', '/news/healthcare'],
      ['Environment', '/news/environment'],
      ['World', '/news/world'],
    ]),
    cat('ds', 'Opinion', '/opinion', [
      ['Editorial', '/opinion/editorial'],
      ['Views', '/opinion/views'],
      ['Interviews', '/opinion/interviews'],
      ['Tribute', '/opinion/tribute'],
    ]),
    cat('ds', 'Business', '/business', [
      ['Economy', '/business/economy'],
      ['Agriculture', '/business/agriculture'],
      ['Industry', '/business/industries'],
      ['Startups', '/business/startups'],
      ['Global Economy', '/business/global-economy'],
    ]),
    cat('ds', 'Sports', '/sports', [
      ['Cricket', '/sports/cricket'],
      ['Football', '/sports/football'],
      ['Tennis', '/sports/more-sports/tennis'],
      ['Other Sports', '/sports/more-sports'],
    ]),
    cat('ds', 'Lifestyle', '/life-living', [
      ['Fashion', '/life-living/fashion-beauty'],
      ['Relationships', '/life-living/relationships-family'],
      ['Health and Wellness', '/life-living/health-fitness'],
      ['Food and Recipe', '/life-living/food-recipes'],
      ['Travel and Leisure', '/lifestyle/travelogue'],
    ]),
    cat('ds', 'Culture', '/culture', [
      ['Entertainment', '/culture/entertainment'],
      ['Books and Literature', '/culture/books-literature'],
      ['Heritage', '/culture/heritage'],
      ['TV & Film', '/culture/tv-film'],
      ['Music', '/culture/music'],
      ['Theatre & Arts', '/culture/theatre-arts'],
    ]),
    cat('ds', 'Slow Reads', '/slow-reads', [
      ['In Focus', '/slow-reads/focus'],
      ['Geopolitical Insights', '/slow-reads/geopolitical-insights'],
      ['Big Picture', '/slow-reads/big-picture'],
      ['Wisdom', '/slow-reads/wisdom'],
      ['Unheard Voices', '/slow-reads/unheard-voices'],
    ]),
    cat('ds', 'Youth', '/youth', [
      ['Academics', '/youth/education-0'],
      ['Career and Skills', '/youth/careers'],
      ['Campus Life', '/youth/campus-life'],
      ['Off Campus', '/youth/campus'],
      ['Pop Culture', '/youth/pop-culture'],
    ]),
  ],
};

export const TBS_SOURCE: NewsSourceMeta = {
  id: 'tbs',
  name: 'The Business Standard',
  shortName: 'TBS',
  baseUrl: 'https://www.tbsnews.net',
  latest: { label: 'Latest', path: '/latest', source: 'tbs' },
  home: { label: 'Latest', path: '/latest', source: 'tbs' },
  categories: [
    cat('tbs', 'Latest', '/latest'),
    cat('tbs', 'Top', '/'),
    cat('tbs', 'Economy', '/economy', [
      ['Banking', '/economy/banking'],
      ['Stocks', '/economy/stocks'],
      ['Industry', '/economy/industry'],
      ['Bazaar', '/economy/bazaar'],
      ['RMG', '/economy/rmg'],
      ['Corporates', '/economy/corporates'],
      ['Aviation', '/economy/aviation'],
      ['Energy', '/economy/energy'],
      ['Budget', '/economy/budget'],
      ['NBR', '/nbr'],
    ]),
    cat('tbs', 'Bangladesh', '/bangladesh', [
      ['Politics', '/bangladesh/politics'],
      ['Crime', '/bangladesh/crime'],
      ['Court', '/bangladesh/court'],
      ['Education', '/bangladesh/education'],
      ['Health', '/bangladesh/health'],
    ]),
    cat('tbs', 'World', '/world', [
      ['South Asia', '/world/south-asia'],
      ['USA', '/worldbiz/usa'],
      ['China', '/worldbiz/china'],
    ]),
    cat(
      'tbs',
      'Opinion',
      '/thoughts',
      [
        ['Analysis', '/analysis'],
        ['Interviews', '/interviews'],
        ['Long Read', '/long-read'],
        ['Explainer', '/explainer'],
      ],
      'Thoughts',
    ),
    cat('tbs', 'Features', '/features', [
      ['Panorama', '/features/panorama'],
      ['Big Picture', '/features/big-picture'],
      ['Pursuit', '/features/pursuit'],
      ['Habitat', '/features/habitat'],
      ['Tales from the Edge', '/features/tales-from-the-edge'],
      ['Splash', '/splash'],
      ['Mode', '/features/mode'],
      ['Tech', '/tech'],
      ['Explorer', '/features/explorer'],
      ['Brands', '/features/brands'],
      ['In Focus', '/features/focus'],
      ['Book Review', '/features/book-review'],
      ['Earth', '/environment/nature'],
      ['Food', '/features/food'],
      ['Luxury', '/features/luxury'],
      ['Wheels', '/features/wheels'],
    ]),
    cat('tbs', 'Sports', '/sports', [
      ['Cricket', '/sports/cricket'],
      ['Football', '/sports/football'],
    ]),
    cat(
      'tbs',
      'More',
      '/offbeat',
      [
        ['Climate Change', '/environment/climate-change'],
        ['Supplement', '/supplement'],
        ['Magazine', '/magazine'],
      ],
      'Offbeat',
    ),
  ],
};

export const NEW_AGE_SOURCE: NewsSourceMeta = {
  id: 'na',
  name: 'New Age',
  shortName: 'New Age',
  baseUrl: 'https://www.newagebd.net',
  latest: { label: 'Latest', path: '/latest', source: 'na' },
  home: { label: 'Latest', path: '/latest', source: 'na' },
  categories: [
    cat('na', 'Latest', '/latest'),
    cat('na', 'Front Page', '/'),
    cat('na', 'Bangladesh', '/articlelist/41/bangladesh', [
      ['Country', '/articlelist/49/country'],
      ['Politics', '/articlelist/42/politics'],
      ['Foreign Affairs', '/articlelist/47/foreign-affairs'],
      ['Elections', '/articlelist/44/elections'],
      ['Education', '/articlelist/46/education'],
      ['Environment', '/articlelist/45/environment-climate-change'],
      ['Human Rights', '/articlelist/43/human-rights'],
      ['Diaspora', '/articlelist/48/diaspora'],
      ['Law & Order', '/articlelist/151/law-order'],
    ]),
    cat('na', 'Business', '/articlelist/29/business-economy', [
      ['Apparel', '/articlelist/93/apparel'],
      ['Banking', '/articlelist/90/banking'],
      ['Commodities', '/articlelist/97/commodities'],
      ['Power & Energy', '/articlelist/96/power-energy'],
      ['Stocks', '/articlelist/92/stocks'],
      ['Tax', '/articlelist/91/tax'],
      ['Telecom', '/articlelist/94/telecom'],
      ['Trade & Commerce', '/articlelist/95/trade-commerce'],
      ['Corporate', '/articlelist/119/corporate'],
    ]),
    cat('na', 'World', '/articlelist/31/world', [
      ['Asia', '/articlelist/36/asia'],
      ['South Asia', '/articlelist/73/south-asia'],
      ['Africa', '/articlelist/75/africa'],
      ['Europe', '/articlelist/37/europe'],
      ['Middle East', '/articlelist/39/middle-east'],
      ['Latin America', '/articlelist/74/latin-america'],
      ['North America', '/articlelist/38/north-america'],
      ['Oceania', '/articlelist/76/oceania'],
    ]),
    cat('na', 'Sports', '/articlelist/22/sports', [
      ['Cricket', '/articlelist/85/cricket'],
      ['Football', '/articlelist/86/football'],
      ['Tennis', '/articlelist/87/tennis'],
      ['Chess', '/articlelist/89/chess'],
      ['Golf', '/articlelist/88/golf'],
      ['Hockey', '/articlelist/84/hockey'],
      ['FIFA World Cup 2026', '/articlelist/117/fifa-world-cup-2026'],
    ]),
    cat('na', 'Editorial', '/articlelist/25/editorial'),
    cat('na', 'Timeout', '/articlelist/27/entertainment', [
      ['Exhibition', '/articlelist/83/exhibition'],
      ['Film', '/articlelist/78/film'],
      ['Literature', '/articlelist/82/literature'],
      ['Music', '/articlelist/81/music'],
      ['Television', '/articlelist/80/television'],
      ['Theatre', '/articlelist/79/theatre'],
      ['OTT', '/articlelist/77/ott'],
    ]),
    cat(
      'na',
      'More',
      '/articlelist/12/science-n-technology',
      [
        ['Health', '/articlelist/10/health'],
        ['Campus Bites', '/articlelist/107/campus-bites'],
        ['Specials', '/articlelist/7/new-age-specials'],
        ['Business Magazine', '/articlelist/112/new-age-business-magazine'],
        ['Magazine', '/articlelist/135/magazine'],
        ['Supplement', '/articlelist/136/supplementary'],
      ],
      'Sci & Tech',
    ),
  ],
};

export const ALL_SOURCES: NewsSourceMeta[] = [DAILY_STAR_SOURCE, TBS_SOURCE, NEW_AGE_SOURCE];

export function sourceById(id: string): NewsSourceMeta | undefined {
  return ALL_SOURCES.find((s) => s.id === id);
}

export function categoryOfSection(section: Section): Category | undefined {
  const src = sourceById(section.source);
  if (!src) return undefined;
  return src.categories.find(
    (c) => c.root.path === section.path || c.children.some((k) => k.path === section.path),
  );
}

export function highResImage(sourceId: string, url: string): string {
  if (sourceId === 'ds') {
    return url.replace(/\/styles\/[^/]+\/public\//, '/styles/big_580_435/public/');
  }
  if (sourceId === 'tbs') {
    return url.replace(
      /(https:\/\/www\.tbsnews\.net\/sites\/default\/files)\/styles\/[^/]+\/public\//,
      '$1/',
    );
  }
  if (sourceId === 'na') {
    if (/\/files\/img\/default(?:-md)?\.(?:jpe?g|png|webp)/i.test(url)) return url;
    return url.replace(/_(?:medium|og)(\.(?:jpe?g|png|webp))(?=\?|$)/i, '$1');
  }
  return url;
}

export function articleTag(article: Pick<Article, 'source' | 'category'>, showSource: boolean): string {
  const src = sourceById(article.source);
  if (showSource && src) return `${src.shortName} · ${article.category}`;
  return article.category;
}

export function formatTimeAgo(ms: number): string {
  const m = Math.max(1, Math.floor(ms / 60_000));
  if (m < 60) return `${m} min ago`;
  if (m < 1440) return `${Math.floor(m / 60)} h ago`;
  return `${Math.floor(m / 1440)} d ago`;
}
