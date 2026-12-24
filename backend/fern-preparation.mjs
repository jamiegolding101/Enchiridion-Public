// This tiny local text classifier chooses a question, never a diagnosis.
// It learns word frequencies from fictional examples at startup. No patient
// words are added to its training data or sent to a provider.
const topics = [
  {
    examples:['Tired after a full night of sleep', 'My mornings feel different after longer nights',
      'Some days I wake rested and some days I feel tired', 'My sleep differs across mornings'],
    question:'Which mornings felt different, and what would you like to compare?'
  },
  {
    examples:['How can I make time for a walk', 'I want to fit walks around work',
      'I like taking walks along the river', 'Making time for walking outside is hard'],
    question:'What would help you make time for a walk you enjoy?'
  }
];

function words(text) {
  return text.toLowerCase().match(/[a-z]{4,}/g) ?? [];
}

const vocabulary = new Set();
function train(topic) {
  const counts = new Map();
  const samples = topic.examples.flatMap(words);
  for (const word of samples) {
    vocabulary.add(word);
    counts.set(word,(counts.get(word) ?? 0) + 1);
  }
  return {...topic, counts, total:samples.length};
}
const model = topics.map(train);

// Multinomial naive Bayes with add-one smoothing. Use a neutral question
// for unfamiliar or ambiguous wording. These thresholds are for the demo.
export function discussionQuestion(statement) {
  const observed = words(statement).filter(word => vocabulary.has(word));
  const scores = model.map(topic => {
    const score = observed.reduce((sum,word) => {
      const frequency = (topic.counts.get(word) ?? 0) + 1;
      return sum + Math.log(frequency / (topic.total + vocabulary.size));
    },0);
    return {score, question:topic.question};
  }).sort((a,b) => b.score - a.score);
  if (new Set(observed).size < 2 || scores[0].score - scores[1].score < Math.log(3))
    return 'What would you like to talk about first?';
  return scores[0].question;
}

// The model gets just the approved statement. Copy the numbers separately
// from the actual summary so a prediction cannot supply or invent a value.
export function prepareBrief(report, question) {
  const [header, period, summary] = report.split('\n\n');
  const statement = header.split('\n')[1];
  const source = 'Statement · “' + statement + '”';
  if (question === 'priorities') {
    return source + '\nSuggested question · ' + discussionQuestion(statement)
      + '\nCheck with the patient. This suggestion comes from the wording alone.';
  }
  if (!summary) return source + '\nOnly a statement was shared. No measurements are available in this copy.';
  if (period.includes('Comparison period:')) {
    return report.split('\n\nUnreadable days')[0].slice(header.length + 2)
      + '\nSource · Two four-week summaries. Missing days are excluded. These averages cannot explain individual mornings.';
  }
  return period.split('\n')[0] + '\n' + summary.replace('\nSelected: ', ' · ')
    + '\nSource · Seven-day summary. Gaps are excluded. This average cannot show individual exceptions or explain causes.';
}
